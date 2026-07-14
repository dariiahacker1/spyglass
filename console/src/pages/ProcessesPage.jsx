import { useEffect, useMemo, useState } from 'react';
import ProcessUploadForm from '../features/process-upload/ProcessUploadForm';
import ProcessList from '../features/processes/ProcessList';
import ProcessDetailsModal from '../features/processes/ProcessDetailsModal';
import { getProcesses } from '../shared/api/rewriterApi';
import ConsoleTopbar from '../shared/layout/ConsoleTopbar';

export default function ProcessesPage({ activePage, onNavigate }) {
  const [processes, setProcesses] = useState([]);
  const [showForm, setShowForm] = useState(false);
  const [selectedProcess, setSelectedProcess] = useState(null);
  const [search, setSearch] = useState('');
  const [loading, setLoading] = useState(true);
  const [errorMessage, setErrorMessage] = useState('');
  const [viewMode, setViewMode] = useState(() => {
    return localStorage.getItem('spyglass-process-view') || 'comfortable';
  });

  useEffect(() => {
    loadProcesses();
  }, []);

  useEffect(() => {
    localStorage.setItem('spyglass-process-view', viewMode);
  }, [viewMode]);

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

        <ConsoleTopbar
            activePage={activePage}
            onNavigate={onNavigate}
        />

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
              <div className="process-view-switcher" aria-label="Process view">
                <button
                    type="button"
                    className={[
                      'process-view-button',
                      viewMode === 'comfortable'
                          ? 'process-view-button--active'
                          : '',
                    ].join(' ')}
                    onClick={() => setViewMode('comfortable')}
                    aria-label="Three cards per row"
                    title="Comfortable view"
                >
    <span className="material-symbols-outlined">
      view_module
    </span>
                </button>

                <button
                    type="button"
                    className={[
                      'process-view-button',
                      viewMode === 'compact'
                          ? 'process-view-button--active'
                          : '',
                    ].join(' ')}
                    onClick={() => setViewMode('compact')}
                    aria-label="Four cards per row"
                    title="Compact view"
                >
    <span className="material-symbols-outlined">
      grid_view
    </span>
                </button>

                <button
                    type="button"
                    className={[
                      'process-view-button',
                      viewMode === 'list'
                          ? 'process-view-button--active'
                          : '',
                    ].join(' ')}
                    onClick={() => setViewMode('list')}
                    aria-label="List view"
                    title="List view"
                >
    <span className="material-symbols-outlined">
      view_list
    </span>
                </button>
              </div>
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
                <div
                    className="process-empty-state"
                    role="status"
                    aria-live="polite"
                >
                    <p className="process-empty-state__text">
                        Loading processes…
                    </p>
                </div>
            ) : errorMessage ? (
                <div
                    className="process-empty-state"
                    role="alert"
                >
                    <p className="process-empty-state__text">
                        Failed to load processes.
                    </p>
                </div>
            ) : (
              <ProcessList
                  processes={filteredProcesses}
                  onOpenProcess={setSelectedProcess}
                  viewMode={viewMode}
                  search={search}
                  onClearSearch={() => setSearch('')}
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