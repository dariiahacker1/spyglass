import { useMemo, useState } from 'react';
import ProcessUploadForm from '../features/process-upload/ProcessUploadForm';
import ProcessList from '../features/processes/ProcessList';
import '../features/process-upload/process-upload.css';

import Logo from '../assets/icon.svg?react';

const initialProcesses = [
    {
        id: 'order_approve',
        name: 'Order Approval',
        userTaskId: 'review',
        fileName: 'order-approve.bpmn',
        originalXml: '',
        rewrittenXml: '',
        updatedAt: 'Example',
        isExample: true,
    },
    {
        id: 'claims_router',
        name: 'Claims Router',
        userTaskId: 'review_claim',
        fileName: 'claims-router.bpmn',
        originalXml: '',
        rewrittenXml: '',
        updatedAt: 'Example',
        isExample: true,
    },
];

export default function ProcessesPage() {
    const [processes, setProcesses] = useState(initialProcesses);
    const [showForm, setShowForm] = useState(false);
    const [search, setSearch] = useState('');

    const filteredProcesses = useMemo(() => {
        const query = search.trim().toLowerCase();
        if (!query) return processes;

        return processes.filter((process) =>
            [process.name, process.id, process.userTaskId, process.fileName]
                .filter(Boolean)
                .some((value) => value.toLowerCase().includes(query))
        );
    }, [processes, search]);

    const handleAddProcess = (newProcess) => {
        setProcesses((prev) => [newProcess, ...prev]);
        setShowForm(false);
    };

    return (
        <div className="page-shell">
            <div className="page-noise" />

            <header className="topbar">
                <div className="brand">
                    <div className="brand__logo">
                        <Logo className="brand__logo-svg" />
                    </div>

                    <div className="brand__text">
                        <span className="brand__title-main">Spyglass</span>
                        <span className="brand__title-accent">Console</span>
                    </div>
                </div>

                <nav className="topbar__nav">
                    <button className="topbar__nav-item topbar__nav-item--active" type="button">
                        Processes
                    </button>
                    <button className="topbar__nav-item" type="button" disabled>
                        Decisions
                    </button>
                </nav>

                <button className="topbar__settings" type="button" aria-label="Settings">
                    ⚙
                </button>
            </header>

            <main className="processes-layout">
                <section className="hero-panel">
                    <div className="hero-panel__content">
                        <p className="eyebrow">Processes workspace</p>
                        <h1 className="hero-title">Add, preview and manage BPMN processes</h1>
                        <p className="hero-copy">
                            Upload BPMN files, rewrite them through Spyglass AI, and keep them in a clean
                            process catalog with visual previews.
                        </p>
                    </div>
                </section>

                <section className="process-toolbar">
                    <div className="process-search">
                        <span className="process-search__icon">⌕</span>
                        <input
                            type="text"
                            className="process-search__input"
                            placeholder="Search by process name, id, BPMN file or user task..."
                            value={search}
                            onChange={(e) => setSearch(e.target.value)}
                        />
                    </div>

                    <div className="process-toolbar__actions">
                        <div className="process-count">{filteredProcesses.length} processes</div>

                        <button
                            type="button"
                            className="primary-button primary-button--orange"
                            onClick={() => setShowForm(true)}
                        >
                            + New Process
                        </button>
                    </div>
                </section>

                <ProcessList processes={filteredProcesses} />

                {showForm && (
                    <div className="modal-overlay">
                        <div className="modal-shell">
                            <ProcessUploadForm
                                onSuccess={handleAddProcess}
                                onClose={() => setShowForm(false)}
                            />
                        </div>
                    </div>
                )}
            </main>
        </div>
    );
}