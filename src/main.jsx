import React from 'react';
import { createRoot } from 'react-dom/client';
import { TalkApp } from './talk';
import './app.css';

// The test app is only the talk feature. In ShadowFit, <TalkApp /> sits behind a Talk tab instead.
createRoot(document.getElementById('root')).render(<TalkApp />);
