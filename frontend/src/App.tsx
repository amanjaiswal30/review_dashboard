import { NavLink, Route, Routes } from "react-router-dom";
import Overview from "./pages/Overview";
import PrPage from "./pages/PrPage";
import PluginsPage from "./pages/PluginsPage";
import ReviewersPage from "./pages/ReviewersPage";
import ReviewerDetailPage from "./pages/ReviewerDetailPage";
import EscapesPage from "./pages/EscapesPage";
import ReplayPage from "./pages/ReplayPage";
import ComparePage from "./pages/ComparePage";

export default function App() {
  return (
    <div className="layout">
      <nav className="sidebar" aria-label="Main">
        <div className="brand"><span className="logo" aria-hidden="true" />Review Dashboard</div>
        <NavLink to="/" end>Review queue</NavLink>
        <NavLink to="/reviewers">AI reviewers</NavLink>
        <NavLink to="/compare">Compare</NavLink>
        <NavLink to="/escapes">Escapes</NavLink>
        <NavLink to="/replay">Replay</NavLink>
        <NavLink to="/plugins">Plugins</NavLink>
        <a href="/swagger-ui.html">API docs</a>
      </nav>
      <main className="content">
        <Routes>
          <Route path="/" element={<Overview />} />
          <Route path="/prs/:id" element={<PrPage />} />
          <Route path="/reviewers" element={<ReviewersPage />} />
          <Route path="/reviewers/:id" element={<ReviewerDetailPage />} />
          <Route path="/escapes" element={<EscapesPage />} />
          <Route path="/compare" element={<ComparePage />} />
          <Route path="/replay" element={<ReplayPage />} />
          <Route path="/plugins" element={<PluginsPage />} />
        </Routes>
      </main>
    </div>
  );
}
