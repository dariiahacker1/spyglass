import { useEffect, useMemo, useState } from 'react';
import BpmnPreview from '../process-upload/BpmnPreview';

export default function ProcessDetailsModal({ process, onClose }) {
  const [downloadUrl, setDownloadUrl] = useState('');

  const rewrittenFileName = useMemo(() => {
    return `${process.processKey || 'process'}-rewritten.bpmn`;
  }, [process.processKey]);

  useEffect(() => {
    if (!process?.rewrittenBpmnXml) {
      setDownloadUrl('');
      return;
    }

    const url = URL.createObjectURL(
      new Blob([process.rewrittenBpmnXml], { type: 'application/xml;charset=utf-8' })
    );
    setDownloadUrl(url);

    return () => {
      URL.revokeObjectURL(url);
    };
  }, [process]);

  if (!process) return null;

  const handleDownload = () => {
    if (!downloadUrl) return;

    const link = document.createElement('a');
    link.href = downloadUrl;
    link.download = rewrittenFileName;
    document.body.appendChild(link);
    link.click();
    link.remove();
  };

  return (
    <div className="modal-overlay" onClick={onClose}>
      <div
        className="modal-shell"
        onClick={(event) => event.stopPropagation()}
      >
        <section className="upload-grid">
          <div className="panel panel--form">
            <div className="panel__header">
              <div>
                <p className="panel__eyebrow">Process details</p>
                <h2 className="panel__title">{process.name}</h2>
              </div>
            </div>

            <div className="upload-form">
              <div className="field">
                <span className="field__label">User task</span>
                <div className="details-value">{process.userTaskId || '—'}</div>
              </div>

              <div className="field">
                <span className="field__label">Process key</span>
                <div className="details-value details-value--mono">
                  {process.processKey || '—'}
                </div>
              </div>

              <div className="field">
                <span className="field__label">Policy ID</span>
                <div className="details-value details-value--mono">
                  {process.policyId || '—'}
                </div>
              </div>

              <button
                type="button"
                className="secondary-button"
                onClick={handleDownload}
                disabled={!process.rewrittenBpmnXml}
              >
                Download rewritten BPMN
              </button>

              <button
                type="button"
                className="secondary-button"
                onClick={onClose}
              >
                Close
              </button>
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
                key={`details-original-${process.processKey}-${process.originalBpmnXml?.length || 0}`}
                xml={process.originalBpmnXml}
                title="Original BPMN"
              />
              <BpmnPreview
                key={`details-rewritten-${process.processKey}-${process.rewrittenBpmnXml?.length || 0}`}
                xml={process.rewrittenBpmnXml}
                title="Rewritten BPMN"
              />
            </div>
          </div>
        </section>
      </div>
    </div>
  );
}