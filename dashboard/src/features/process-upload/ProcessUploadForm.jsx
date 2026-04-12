import { useEffect, useMemo, useState } from 'react';
import BpmnPreview from './BpmnPreview';

export default function ProcessUploadForm({ onSuccess, onClose }) {
    const [file, setFile] = useState(null);
    const [processName, setProcessName] = useState('');
    const [processId, setProcessId] = useState('');
    const [originalXml, setOriginalXml] = useState('');
    const [rewrittenXml, setRewrittenXml] = useState('');
    const [userTaskId, setUserTaskId] = useState('');
    const [status, setStatus] = useState('idle');
    const [errorMessage, setErrorMessage] = useState('');
    const [downloadUrl, setDownloadUrl] = useState('');
    const [rewrittenFileName, setRewrittenFileName] = useState('');

    const canRewrite = useMemo(() => {
        return Boolean(file && originalXml && userTaskId.trim());
    }, [file, originalXml, userTaskId]);

    const canSave = useMemo(() => {
        return Boolean(
            file &&
            originalXml &&
            processName.trim() &&
            processId.trim() &&
            userTaskId.trim()
        );
    }, [file, originalXml, processName, processId, userTaskId]);

    useEffect(() => {
        return () => {
            if (downloadUrl) {
                URL.revokeObjectURL(downloadUrl);
            }
        };
    }, [downloadUrl]);

    const resetRewriteState = () => {
        setStatus('idle');
        setErrorMessage('');
        setRewrittenXml('');
        setRewrittenFileName('');

        if (downloadUrl) {
            URL.revokeObjectURL(downloadUrl);
            setDownloadUrl('');
        }
    };

    const handleFileChange = async (event) => {
        const selectedFile = event.target.files?.[0];

        resetRewriteState();

        if (!selectedFile) {
            setFile(null);
            setOriginalXml('');
            return;
        }

        const isBpmnLike =
            selectedFile.name.endsWith('.bpmn') ||
            selectedFile.name.endsWith('.xml') ||
            selectedFile.type.includes('xml');

        if (!isBpmnLike) {
            setFile(null);
            setOriginalXml('');
            setStatus('error');
            setErrorMessage('Загрузи BPMN/XML файл.');
            return;
        }

        try {
            const text = await selectedFile.text();

            setFile(selectedFile);
            setOriginalXml(text);

            if (!processName.trim()) {
                const baseName = selectedFile.name.replace(/\.(bpmn|xml)$/i, '');
                setProcessName(baseName);
            }

            if (!processId.trim()) {
                const normalizedId = selectedFile.name
                    .replace(/\.(bpmn|xml)$/i, '')
                    .trim()
                    .toLowerCase()
                    .replace(/\s+/g, '_')
                    .replace(/[^a-z0-9_]/g, '_');
                setProcessId(normalizedId);
            }
        } catch (error) {
            console.error(error);
            setFile(null);
            setOriginalXml('');
            setStatus('error');
            setErrorMessage('Не удалось прочитать файл.');
        }
    };

    const handleRewrite = async (event) => {
        event.preventDefault();

        if (!canRewrite) {
            setStatus('error');
            setErrorMessage('Нужны файл и userTaskId.');
            return;
        }

        try {
            setStatus('loading');
            setErrorMessage('');

            if (downloadUrl) {
                URL.revokeObjectURL(downloadUrl);
                setDownloadUrl('');
            }

            const formData = new FormData();
            formData.append('file', file);
            formData.append('userTaskId', userTaskId.trim());

            const response = await fetch('/api/v1/rewrite/file', {
                method: 'POST',
                body: formData,
            });

            if (!response.ok) {
                const text = await response.text();
                throw new Error(text || `Request failed: ${response.status}`);
            }

            const blob = await response.blob();
            const rewrittenText = await blob.text();

            const contentDisposition = response.headers.get('content-disposition') || '';
            const match = contentDisposition.match(/filename="?([^"]+)"?/i);
            const fileName = match?.[1] || `rewritten-${file.name}`;

            const objectUrl = URL.createObjectURL(
                new Blob([rewrittenText], { type: 'application/xml' })
            );

            setRewrittenXml(rewrittenText);
            setDownloadUrl(objectUrl);
            setRewrittenFileName(fileName);
            setStatus('success');
        } catch (error) {
            console.error('Rewrite failed:', error);
            setStatus('error');
            setErrorMessage(error.message || 'Failed to rewrite BPMN.');
        }
    };

    const handleDownload = () => {
        if (!downloadUrl) return;

        const link = document.createElement('a');
        link.href = downloadUrl;
        link.download = rewrittenFileName || 'rewritten-process.bpmn';
        document.body.appendChild(link);
        link.click();
        link.remove();
    };

    const handleSaveProcess = () => {
        if (!canSave) {
            setStatus('error');
            setErrorMessage('Заполни process name, process id, userTaskId и загрузи BPMN.');
            return;
        }

        const processPayload = {
            id: processId.trim(),
            name: processName.trim(),
            userTaskId: userTaskId.trim(),
            fileName: file?.name || `${processId.trim()}.bpmn`,
            originalXml,
            rewrittenXml,
            updatedAt: new Date().toLocaleString(),
        };

        if (onSuccess) {
            onSuccess(processPayload);
        }
    };

    return (
        <section className="upload-grid">
            <div className="panel panel--form">
                <div className="panel__header">
                    <div>
                        <p className="panel__eyebrow">Rewrite configuration</p>
                        <h2 className="panel__title">Upload process</h2>
                    </div>
                </div>

                <form className="upload-form" onSubmit={handleRewrite}>
                    <label className="field">
                        <span className="field__label">Process name</span>
                        <input
                            type="text"
                            className="text-input"
                            placeholder="e.g. Order Approval"
                            value={processName}
                            onChange={(e) => setProcessName(e.target.value)}
                        />
                    </label>

                    <label className="field">
                        <span className="field__label">Process ID</span>
                        <input
                            type="text"
                            className="text-input"
                            placeholder="e.g. order_approve"
                            value={processId}
                            onChange={(e) => setProcessId(e.target.value)}
                        />
                    </label>

                    <label className="field">
                        <span className="field__label">BPMN file</span>
                        <label className="file-dropzone">
                            <input
                                type="file"
                                accept=".bpmn,.xml"
                                onChange={handleFileChange}
                                className="file-dropzone__input"
                            />
                            <span className="file-dropzone__title">
                                {file ? file.name : 'Drop BPMN here or click to upload'}
                            </span>
                            <span className="file-dropzone__subtitle">
                                Supported: .bpmn, .xml
                            </span>
                        </label>
                    </label>

                    <label className="field">
                        <span className="field__label">User Task ID</span>
                        <input
                            type="text"
                            className="text-input"
                            placeholder="e.g. review"
                            value={userTaskId}
                            onChange={(e) => setUserTaskId(e.target.value)}
                        />
                    </label>

                    <div className="endpoint-box">
                        <span className="endpoint-box__label">Target endpoint</span>
                        <code className="endpoint-box__code">POST /api/v1/rewrite/file</code>
                    </div>

                    <button
                        type="submit"
                        className="primary-button"
                        disabled={!canRewrite || status === 'loading'}
                    >
                        {status === 'loading' ? 'Rewriting...' : 'Rewrite process'}
                    </button>

                    {rewrittenXml && (
                        <button
                            type="button"
                            className="secondary-button"
                            onClick={handleDownload}
                        >
                            Download rewritten BPMN
                        </button>
                    )}

                    <button
                        type="button"
                        className="secondary-button"
                        onClick={handleSaveProcess}
                        disabled={!canSave}
                    >
                        Save process
                    </button>

                    {onClose && (
                        <button
                            type="button"
                            className="secondary-button"
                            onClick={onClose}
                        >
                            Cancel
                        </button>
                    )}

                    {status === 'success' && (
                        <div className="message message--success">
                            Rewrite complete. Preview updated.
                        </div>
                    )}

                    {status === 'error' && (
                        <div className="message message--error">{errorMessage}</div>
                    )}
                </form>
            </div>

            <div className="panel panel--preview-stack">
                <div className="panel__header">
                    <div>
                        <p className="panel__eyebrow">Process comparison</p>
                        <h2 className="panel__title">Original vs rewritten</h2>
                    </div>
                </div>

                <div className="preview-split">
                    <BpmnPreview
                        key={originalXml || 'empty-original'}
                        xml={originalXml}
                        title="Original BPMN"
                        userTaskId={userTaskId}
                    />
                    <BpmnPreview
                        key={rewrittenXml || 'empty-rewritten'}
                        xml={rewrittenXml}
                        title="Rewritten BPMN"
                        userTaskId={userTaskId}
                    />
                </div>
            </div>
        </section>
    );
}