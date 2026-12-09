import { NavLink, Route, Routes } from "react-router-dom";
import Overview from "./pages/Overview";
import PrPage from "./pages/PrPage";
import PluginsPage from "./pages/PluginsPage";
import ReviewersPage from "./pages/ReviewersPage";
import ReviewerDetailPage from "./pages/ReviewerDetailPage";
import EscapesPage from "./pages/EscapesPage";
import ReplayPage from "./pages/ReplayPage";
import ComparePage from "./pages/ComparePage";
import { PAGES } from "./labels";

export default function App() {
  return (
    <div className="layout">
      <nav className="sidebar" aria-label="Main">
        <div className="brand"><span className="logo" aria-hidden="true" />Review Dashboard</div>

        <div className="nav-group">Today</div>
        <NavLink to="/" end>{PAGES.queue.nav}</NavLink>

        <div className="nav-group">Is the bot worth it?</div>
        <NavLink to="/reviewers">{PAGES.bots.nav}</NavLink>
        <NavLink to="/escapes">{PAGES.escapes.nav}</NavLink>
        <NavLink to="/replay">{PAGES.replay.nav}</NavLink>
        <NavLink to="/compare">{PAGES.compare.nav}</NavLink>

        <div className="nav-group">Settings</div>
        <NavLink to="/plugins">{PAGES.setup.nav}</NavLink>
        <a href="/swagger-ui.html">API (for developers)</a>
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
