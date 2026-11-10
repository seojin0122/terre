import { createRoot } from 'react-dom/client';
import { BrowserRouter } from 'react-router';
import { RenewalApp } from './renewal/RenewalApp';

createRoot(document.getElementById('root')!).render(
  <BrowserRouter><RenewalApp /></BrowserRouter>,
);
