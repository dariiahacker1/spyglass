import Logo from '../../assets/icon.svg?react';

export default function ConsoleTopbar({ activePage, onNavigate }) {
    return (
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
                <button
                    type="button"
                    className={[
                        'topbar__nav-item',
                        activePage === 'processes' ? 'topbar__nav-item--active' : '',
                    ].join(' ')}
                    onClick={() => onNavigate('processes')}
                >
                    Processes
                </button>

                <button
                    type="button"
                    className={[
                        'topbar__nav-item',
                        activePage === 'policies' ? 'topbar__nav-item--active' : '',
                    ].join(' ')}
                    onClick={() => onNavigate('policies')}
                >
                    Policies
                </button>
            </nav>
        </header>
    );
}