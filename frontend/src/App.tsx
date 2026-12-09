import { NavLink, Route, Routes } from "react-router-dom";
import Overview from "./pages/Overview";
import PrPage from "./pages/PrPage";
import PluginsPage from "./pages/PluginsPage";

export default function App() {
  return (
    <div className="layout">
      <nav className="sidebar" aria-label="Main">
        <div className="brand"><span className="logo" aria-hidden="true" />Review Dashboard</div>
        <NavLink to="/" end>Review queue</NavLink>
        <NavLink to="/plugins">Plugins</NavLink>
        <a href="/swagger-ui.html">API docs</a>
      </nav>
      <main className="content">
        <Routes>
          <Route path="/" element={<Overview />} />
          <Route path="/prs/:id" element={<PrPage />} />
          <Route path="/plugins" element={<PluginsPage />} />
        </Routes>
      </main>
    </div>
  );
}
