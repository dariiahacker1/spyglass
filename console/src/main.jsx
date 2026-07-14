import React from 'react';
import ReactDOM from 'react-dom/client';
import App from './App';
import './styles/globals.css';

import 'bpmn-js/dist/assets/diagram-js.css';
import 'bpmn-js/dist/assets/bpmn-js.css';
import 'bpmn-js/dist/assets/bpmn-font/css/bpmn.css';

import './styles/console-ui.css';
import './features/process-upload/process-upload.css';
import './features/policies/policy-editor.css';

ReactDOM.createRoot(document.getElementById('root')).render(<App />);