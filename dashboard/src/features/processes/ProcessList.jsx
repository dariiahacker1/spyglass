import ProcessCard from './ProcessCard';

export default function ProcessList({ processes, onOpenProcess }) {
  if (!processes.length) {
    return (
      <section className="empty-processes">
        <div className="empty-processes__inner">
          <p className="empty-processes__eyebrow">No processes yet</p>
          <h2 className="empty-processes__title">No uploaded processes</h2>
          <p className="empty-processes__copy">
            Rewrite a BPMN process and save it to see it here.
          </p>
        </div>
      </section>
    );
  }

  return (
    <section className="process-card-grid">
      {processes.map((process) => (
        <ProcessCard
          key={process.processKey}
          process={process}
          onOpen={onOpenProcess}
        />
      ))}
    </section>
  );
}