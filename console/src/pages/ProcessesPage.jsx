import { useEffect, useMemo, useState } from 'react';
import ProcessUploadForm from '../features/process-upload/ProcessUploadForm';
import ProcessList from '../features/processes/ProcessList';
import ProcessDetailsModal from '../features/processes/ProcessDetailsModal';
import Logo from '../assets/icon.svg?react';
import { getProcesses } from '../shared/api/rewriterApi';

export default function ProcessesPage() {
  const [processes, setProcesses] = useState([]);
  const [showForm, setShowForm] = useState(false);
  const [selectedProcess, setSelectedProcess] = useState(null);
  const [search, setSearch] = useState('');
  const [loading, setLoading] = useState(true);
  const [errorMessage, setErrorMessage] = useState('');

  useEffect(() => {
    loadProcesses();
  }, []);

  const loadProcesses = async () => {
    try {
      setLoading(true);
      setErrorMessage('');
      const data = await getProcesses();
      setProcesses(data);
    } catch (error) {
      console.error(error);
      setErrorMessage(error.message || 'Failed to load processes.');
    } finally {
      setLoading(false);
    }
  };

  const filteredProcesses = useMemo(() => {
    const query = search.trim().toLowerCase();

    if (!query) {
      return processes;
    }

    return processes.filter((process) =>
        [process.name, process.processKey, process.userTaskId]
            .filter(Boolean)
            .some((value) => value.toLowerCase().includes(query))
    );
  }, [processes, search]);

  const handleAddProcess = async (newProcess) => {
    setShowForm(false);

    setProcesses((prev) => {
      const rest = prev.filter((item) => item.processKey !== newProcess.processKey);
      return [newProcess, ...rest];
    });

    try {
      const data = await getProcesses();
      setProcesses(data);
    } catch (error) {
      console.error(error);
    }
  };

  const processCountLabel =
      filteredProcesses.length === 1
          ? '1 process'
          : `${filteredProcesses.length} processes`;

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

          <nav className="topbar__nav" aria-label="Primary">
            <button className="topbar__nav-item topbar__nav-item--active" type="button">
              Processes
            </button>
          </nav>
        </header>

        <main className="processes-layout">
          <section className="process-toolbar">
            <div className="process-search">
            <span className="material-symbols-outlined process-search__icon" aria-hidden="true">
              search
            </span>
              <input
                  type="text"
                  className="process-search__input"
                  placeholder="Search by process name or user task"
                  value={search}
                  onChange={(e) => setSearch(e.target.value)}
              />
            </div>

            <div className="process-toolbar__actions">
              <div className="process-count">{processCountLabel}</div>

              <button
                  type="button"
                  className="primary-button primary-button--toolbar"
                  onClick={() => setShowForm(true)}
              >
              <span className="material-symbols-outlined primary-button__icon" aria-hidden="true">
                add
              </span>
                <span>New process</span>
              </button>
            </div>
          </section>

          {loading ? (
              <section className="empty-processes">
                <div className="empty-processes__inner">
                  <p className="empty-processes__eyebrow">Loading</p>
                  <h2 className="empty-processes__title">Loading processes...</h2>
                </div>
              </section>
          ) : errorMessage ? (
              <section className="empty-processes">
                <div className="empty-processes__inner">
                  <p className="empty-processes__eyebrow">Error</p>
                  <h2 className="empty-processes__title">Failed to load processes</h2>
                  <p className="empty-processes__copy">{errorMessage}</p>
                </div>
              </section>
          ) : (
              <ProcessList
                  processes={filteredProcesses}
                  onOpenProcess={setSelectedProcess}
              />
          )}

          {showForm ? (
              <div className="modal-overlay">
                <div className="modal-shell">
                  <ProcessUploadForm
                      onSuccess={handleAddProcess}
                      onClose={() => setShowForm(false)}
                  />
                </div>
              </div>
          ) : null}

          {selectedProcess ? (
              <ProcessDetailsModal
                  process={selectedProcess}
                  onClose={() => setSelectedProcess(null)}
              />
          ) : null}
        </main>
      </div>
  );
}