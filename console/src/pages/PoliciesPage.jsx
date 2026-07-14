import ConsoleTopbar from '../shared/layout/ConsoleTopbar';
import PolicyEditor from '../features/policies/PolicyEditor';

export default function PoliciesPage({ activePage, onNavigate }) {
    return (
        <div className="page-shell">
            <div className="page-noise" />

            <ConsoleTopbar
                activePage={activePage}
                onNavigate={onNavigate}
            />

            <main className="policies-layout">
                <PolicyEditor />
            </main>
        </div>
    );
}