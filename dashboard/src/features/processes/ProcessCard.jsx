import BpmnPreview from '../process-upload/BpmnPreview';

export default function ProcessCard({ process, onOpen }) {
  const previewXml = process.rewrittenBpmnXml || process.originalBpmnXml;

  return (
    <article
      className="process-card process-card--clickable"
      onClick={() => onOpen?.(process)}
      onKeyDown={(event) => {
        if (event.key === 'Enter' || event.key === ' ') {
          event.preventDefault();
          onOpen?.(process);
        }
      }}
      role="button"
      tabIndex={0}
    >
      <div className="process-card__header">
        <div>
          <h3 className="process-card__title">{process.name}</h3>
          <p className="process-card__subtitle">{process.userTaskId}</p>
        </div>
      </div>

      <div className="process-card__preview process-card__preview--large">
        {previewXml ? (
          <BpmnPreview xml={previewXml} title="" compact />
        ) : (
          <div className="process-card__preview-empty">No BPMN preview available</div>
        )}
      </div>
    </article>
  );
}