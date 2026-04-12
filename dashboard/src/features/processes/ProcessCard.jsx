import BpmnPreview from '../process-upload/BpmnPreview';

export default function ProcessCard({ process }) {
    const previewXml = process.rewrittenXml || process.originalXml;

    return (
        <article className="process-card">
            <div className="process-card__header">
                <div>
                    <h3 className="process-card__title">{process.name}</h3>
                    <p className="process-card__id">{process.id}</p>
                </div>

                {process.isExample ? (
                    <span className="process-card__badge">Example</span>
                ) : (
                    <span className="process-card__badge process-card__badge--saved">Saved</span>
                )}
            </div>

            <div className="process-card__preview">
                {previewXml ? (
                    <BpmnPreview
                        key={previewXml}
                        xml={previewXml}
                        title=""
                        userTaskId={process.userTaskId}
                        compact
                    />
                ) : (
                    <div className="process-card__preview-empty">Preview will appear here</div>
                )}
            </div>

            <div className="process-card__meta">
                <div className="process-card__meta-box">
                    <span className="process-card__meta-label">BPMN file</span>
                    <span className="process-card__meta-value">{process.fileName}</span>
                </div>

                <div className="process-card__meta-box process-card__meta-box--accent">
                    <span className="process-card__meta-label">AI task</span>
                    <span className="process-card__meta-value">{process.userTaskId}</span>
                </div>
            </div>

            <div className="process-card__footer">
                <span>{process.updatedAt}</span>
            </div>
        </article>
    );
}