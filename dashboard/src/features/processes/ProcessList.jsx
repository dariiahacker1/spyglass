import ProcessCard from './ProcessCard';

export default function ProcessList({ processes }) {
    if (!processes.length) {
        return (
            <section className="empty-processes">
                <div className="empty-processes__inner">
                    <p className="empty-processes__eyebrow">No processes yet</p>
                    <h2 className="empty-processes__title">Your process catalog is empty</h2>
                    <p className="empty-processes__copy">
                        Add a new BPMN process and it will appear here with a visual preview.
                    </p>
                </div>
            </section>
        );
    }

    return (
        <section className="process-card-grid">
            {processes.map((process) => (
                <ProcessCard key={`${process.id}-${process.updatedAt}`} process={process} />
            ))}
        </section>
    );
}