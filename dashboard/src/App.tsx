import { Routes, Route, Navigate } from 'react-router-dom';
import Layout from './components/Layout';
import OverviewPage from './pages/OverviewPage';
import ComparePage from './pages/ComparePage';
import ResultsPage from './pages/ResultsPage';
import TimingsPage from './pages/TimingsPage';
import AnalyticsPage from './pages/AnalyticsPage';
import HistoryPage from './pages/HistoryPage';
import SettingsPage from './pages/SettingsPage';

export default function App() {
  return (
    <Layout>
      <Routes>
        <Route path="/" element={<OverviewPage />} />
        <Route path="/compare" element={<ComparePage />} />
        <Route path="/results" element={<ResultsPage />} />
        <Route path="/results/:runId" element={<ResultsPage />} />
        <Route path="/timings" element={<TimingsPage />} />
        <Route path="/timings/:runId" element={<TimingsPage />} />
        <Route path="/analytics" element={<AnalyticsPage />} />
        <Route path="/analytics/:runId" element={<AnalyticsPage />} />
        <Route path="/history" element={<HistoryPage />} />
        <Route path="/settings" element={<SettingsPage />} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </Layout>
  );
}
