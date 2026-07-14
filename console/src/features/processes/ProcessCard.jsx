import BpmnPreview from '../process-upload/BpmnPreview';

export default function ProcessCard({
                                      process,
                                      onOpen,
                                      viewMode = 'comfortable',
                                    }) {
  const previewXml =
      process.rewrittenBpmnXml || process.originalBpmnXml;

  const isList = viewMode === 'list';

  const openProcess = () => {
    onOpen?.(process);
  };

  return (
      <article
          className={[
            'process-card',
            'process-card--clickable',
            isList ? 'process-card--list' : '',
          ].join(' ')}
          onClick={openProcess}
          onKeyDown={(event) => {
            if (event.key === 'Enter' || event.key === ' ') {
              event.preventDefault();
              openProcess();
            }
          }}
          role="button"
          tabIndex={0}
      >
        <div className="process-card__header">
          <div className="process-card__identity">
            <h3 className="process-card__title">
              {process.name}
            </h3>

            <p className="process-card__subtitle">
              {process.userTaskId || 'No user task'}
            </p>
          </div>
        </div>

        {isList ? (
            process.policyId ? (
                <div className="process-card__list-meta">
            <span className="process-card__list-meta-label">
              Policy
            </span>

                  <span className="process-card__list-meta-value">
              {process.policyId}
            </span>
                </div>
            ) : null
        ) : (
            <div className="process-card__preview process-card__preview--large">
              {previewXml ? (
                  <BpmnPreview
                      xml={previewXml}
                      title=""
                      compact
                  />
              ) : (
                  <div className="process-card__preview-empty">
                    No BPMN preview available
                  </div>
              )}
            </div>
        )}
      </article>
  );
}