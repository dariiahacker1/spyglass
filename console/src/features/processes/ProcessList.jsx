import ProcessCard from './ProcessCard';

export default function ProcessList({
                                        processes,
                                        onOpenProcess,
                                        viewMode = 'comfortable',
                                        search = '',
                                        onClearSearch,
                                    }) {
    const query = search.trim();

    if (!processes.length) {
        return (
            <section className="process-empty-state">
                <p className="process-empty-state__text">
                    {query ? (
                        <>
                            No processes found for <strong>“{query}”</strong>.
                        </>
                    ) : (
                        'No processes yet.'
                    )}
                </p>

                {query ? (
                    <button
                        type="button"
                        className="process-empty-state__clear"
                        onClick={onClearSearch}
                    >
                        Clear search
                    </button>
                ) : null}
            </section>
        );
    }

    return (
        <section
            className={[
                'process-card-grid',
                `process-card-grid--${viewMode}`,
            ].join(' ')}
        >
            {processes.map((process) => (
                <ProcessCard
                    key={process.processKey}
                    process={process}
                    onOpen={onOpenProcess}
                    viewMode={viewMode}
                />
            ))}
        </section>
    );
}