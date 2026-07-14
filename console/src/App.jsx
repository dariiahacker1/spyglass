import { useState } from 'react';
import ProcessesPage from './pages/ProcessesPage';
import PoliciesPage from "./pages/PoliciesPage.jsx";

export default function App() {
  const [activePage, setActivePage] = useState('processes');

  if (activePage === 'policies') {
    return (
        <PoliciesPage
            activePage={activePage}
            onNavigate={setActivePage}
        />
    );
  }

  return (
      <ProcessesPage
          activePage={activePage}
          onNavigate={setActivePage}
      />
  );
}