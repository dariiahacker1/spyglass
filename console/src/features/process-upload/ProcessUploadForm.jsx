import { useEffect, useMemo, useState } from 'react';
import BpmnPreview from './BpmnPreview';
import {
  uploadPolicyFile,
  rewritePreview,
  uploadProcessFile,
  rewriteProcess,
  getProcess,
} from '../../shared/api/rewriterApi';

function normalizeProcessKey(value) {
  return value
    .trim()
    .toLowerCase()
    .replace(/\.(bpmn|xml)$/i, '')
    .replace(/\s+/g, '_')
    .replace(/[^a-z0-9_]/g, '_')
    .replace(/_+/g, '_')
    .replace(/^_+|_+$/g, '');
}

export default function ProcessUploadForm({ onSuccess, onClose }) {
  const [policyFile, setPolicyFile] = useState(null);
  const [processFile, setProcessFile] = useState(null);
  const [name, setName] = useState('');
  const [userTaskId, setUserTaskId] = useState('');

  const [originalXml, setOriginalXml] = useState('');
  const [rewrittenXml, setRewrittenXml] = useState('');

  const [policyId, setPolicyId] = useState('');
  const [previewReady, setPreviewReady] = useState(false);
  const [savedProcess, setSavedProcess] = useState(null);

  const [downloadUrl, setDownloadUrl] = useState('');
  const [downloadFileName, setDownloadFileName] = useState('rewritten-process.bpmn');

  const [status, setStatus] = useState('idle');
  const [errorMessage, setErrorMessage] = useState('');

  const processKey = useMemo(() => {
    return normalizeProcessKey(name) || normalizeProcessKey(processFile?.name || '') || 'process';
  }, [name, processFile]);

  const canRewrite = useMemo(() => {
    return Boolean(policyFile && processFile && name.trim() && userTaskId.trim());
  }, [policyFile, processFile, name, userTaskId]);

  const canSave = useMemo(() => {
    return Boolean(previewReady && policyId && processFile && name.trim() && userTaskId.trim());
  }, [previewReady, policyId, processFile, name, userTaskId]);

  useEffect(() => {
    return () => {
      if (downloadUrl) {
        URL.revokeObjectURL(downloadUrl);
      }
    };
  }, [downloadUrl]);

  const resetDerivedState = () => {
    setErrorMessage('');
    setPreviewReady(false);
    setSavedProcess(null);
    setPolicyId('');
    setRewrittenXml('');

    if (downloadUrl) {
      URL.revokeObjectURL(downloadUrl);
      setDownloadUrl('');
    }

    setDownloadFileName('rewritten-process.bpmn');
  };

  const handlePolicyChange = (event) => {
    const file = event.target.files?.[0] || null;
    setPolicyFile(file);
    resetDerivedState();
  };

  const handleProcessChange = async (event) => {
    const file = event.target.files?.[0] || null;

    setProcessFile(file);
    resetDerivedState();

    if (!file) {
      setOriginalXml('');
      return;
    }

    try {
      const xml = await file.text();
      setOriginalXml(xml);

      if (!name.trim()) {
        setName(file.name.replace(/\.(bpmn|xml)$/i, ''));
      }
    } catch (error) {
      console.error(error);
      setOriginalXml('');
      setErrorMessage('Failed to read BPMN file.');
    }
  };

  const handleRewrite = async () => {
    if (!canRewrite) {
      setErrorMessage('Upload policy, upload BPMN, enter name and user task ID.');
      return;
    }

    try {
      setStatus('rewriting');
      setErrorMessage('');
      setPreviewReady(false);
      setSavedProcess(null);
      setRewrittenXml('');

      if (downloadUrl) {
        URL.revokeObjectURL(downloadUrl);
        setDownloadUrl('');
      }

      const uploadedPolicy = await uploadPolicyFile(policyFile);
      const resolvedPolicyId = uploadedPolicy.policyId;

      setPolicyId(resolvedPolicyId);

      const preview = await rewritePreview({
        file: processFile,
        processKey,
        name: name.trim(),
        userTaskId: userTaskId.trim(),
        policyId: resolvedPolicyId,
      });

      const nextOriginalXml = preview.originalBpmnXml || originalXml;
      const nextRewrittenXml = preview.rewrittenBpmnXml || '';

      setOriginalXml(nextOriginalXml);
      setRewrittenXml(nextRewrittenXml);
      setPreviewReady(Boolean(nextRewrittenXml));

      if (nextRewrittenXml) {
        const objectUrl = URL.createObjectURL(
          new Blob([nextRewrittenXml], { type: 'application/xml;charset=utf-8' })
        );
        setDownloadUrl(objectUrl);
        setDownloadFileName(`${processKey || 'process'}-rewritten.bpmn`);
      }
    } catch (error) {
      console.error(error);
      setErrorMessage(error.message || 'Failed to rewrite preview.');
    } finally {
      setStatus('idle');
    }
  };

  const handleDownload = () => {
    if (!downloadUrl) return;

    const link = document.createElement('a');
    link.href = downloadUrl;
    link.download = downloadFileName;
    document.body.appendChild(link);
    link.click();
    link.remove();
  };

  const handleSave = async () => {
    if (!canSave) {
      setErrorMessage('Run rewrite preview first.');
      return;
    }

    try {
      setStatus('saving');
      setErrorMessage('');

      await uploadProcessFile({
        file: processFile,
        processKey,
        name: name.trim(),
        userTaskId: userTaskId.trim(),
        policyId,
      });

      await rewriteProcess(processKey);

      const saved = await getProcess(processKey);
      setSavedProcess(saved);
      onSuccess?.(saved);
    } catch (error) {
      console.error(error);
      setErrorMessage(error.message || 'Failed to save process.');
    } finally {
      setStatus('idle');
    }
  };

  return (
    <section className="upload-grid">
      <div className="panel panel--form">
        <div className="panel__header">
          <div>
            <p className="panel__eyebrow">New process</p>
            <h2 className="panel__title">Rewrite preview</h2>
          </div>
        </div>

        <div className="upload-form">
          <label className="field">
            <span className="field__label">Name</span>
            <input
              type="text"
              className="text-input"
              placeholder="Order Approval"
              value={name}
              onChange={(e) => {
                setName(e.target.value);
                resetDerivedState();
              }}
            />
          </label>

          <label className="field">
            <span className="field__label">Policy</span>
            <label className="file-dropzone">
              <input
                type="file"
                accept=".json,application/json"
                onChange={handlePolicyChange}
                className="file-dropzone__input"
              />
              <span className="file-dropzone__title">
                {policyFile ? policyFile.name : 'Select policy JSON'}
              </span>
              <span className="file-dropzone__subtitle">JSON policy file</span>
            </label>
          </label>

          <label className="field">
            <span className="field__label">BPMN file</span>
            <label className="file-dropzone">
              <input
                type="file"
                accept=".bpmn,.xml"
                onChange={handleProcessChange}
                className="file-dropzone__input"
              />
              <span className="file-dropzone__title">
                {processFile ? processFile.name : 'Select BPMN file'}
              </span>
              <span className="file-dropzone__subtitle">.bpmn or .xml</span>
            </label>
          </label>

          <label className="field">
            <span className="field__label">User task ID</span>
            <input
              type="text"
              className="text-input"
              placeholder="reviewTask"
              value={userTaskId}
              onChange={(e) => {
                setUserTaskId(e.target.value);
                resetDerivedState();
              }}
            />
          </label>

          <button
            type="button"
            className="primary-button"
            disabled={!canRewrite || status !== 'idle'}
            onClick={handleRewrite}
          >
            {status === 'rewriting' ? 'Rewriting...' : 'Rewrite'}
          </button>

          <button
            type="button"
            className="secondary-button"
            disabled={!downloadUrl || status !== 'idle'}
            onClick={handleDownload}
          >
            Download rewritten BPMN
          </button>

          <button
            type="button"
            className="secondary-button"
            disabled={!canSave || status !== 'idle'}
            onClick={handleSave}
          >
            {status === 'saving' ? 'Saving...' : 'Save process'}
          </button>

          {savedProcess ? (
            <div className="message message--success">Process saved successfully.</div>
          ) : null}

          {errorMessage ? (
            <div className="message message--error">{errorMessage}</div>
          ) : null}

          {onClose ? (
            <button type="button" className="secondary-button" onClick={onClose}>
              Cancel
            </button>
          ) : null}
        </div>
      </div>

      <div className="panel panel--preview-stack">
        <div className="panel__header">
          <div>
            <p className="panel__eyebrow">Preview</p>
            <h2 className="panel__title">Original and rewritten BPMN</h2>
          </div>
        </div>

        <div className="preview-split">
          <BpmnPreview
            key={`original-${processFile?.name || 'empty'}-${originalXml.length}`}
            xml={originalXml}
            title="Original BPMN"
          />
          <BpmnPreview
            key={`rewritten-${rewrittenXml.length}`}
            xml={rewrittenXml}
            title="Rewritten BPMN"
          />
        </div>
      </div>
    </section>
  );
}