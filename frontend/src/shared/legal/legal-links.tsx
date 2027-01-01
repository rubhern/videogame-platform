import type { ReactNode } from "react";
import { NavLink } from "react-router-dom";


type DocumentKey = "privacidad" | "condiciones" | "aviso-legal" | "cookies";
// The footer's reading order (#283), not the routes' declaration order.
const documents: ReadonlyArray<readonly [DocumentKey, string]> = [
  ["aviso-legal", "Aviso legal"], ["privacidad", "Privacidad"], ["cookies", "Cookies"], ["condiciones", "Condiciones de uso"],
];

/**
 * Shared footer destinations, with optional list items supplied by the shell.
 */
export function LegalLinks({
  productActions,
  legalActions,
}: {
  productActions?: ReactNode;
  legalActions?: ReactNode;
}) {
  return <div className="site-footer-links">
    <nav className="site-footer-column" aria-labelledby="site-footer-product">
      <p className="site-footer-heading" id="site-footer-product">Gameómetro</p>
      <ul>
        <li><NavLink end to="/lanzamientos">Lanzamientos de videojuegos</NavLink></li>
        <li><NavLink end to="/lanzamientos/calendario">Calendario de lanzamientos</NavLink></li>
        <li><NavLink end to="/lanzamientos/proximos">Próximos destacados</NavLink></li>
        <li><NavLink end to="/topometro">TOPómetro</NavLink></li>
        <li><NavLink end to="/lanzamientos/catalogo">Catálogo de videojuegos</NavLink></li>
        <li><NavLink end to="/videojuegos-espanoles">Videojuegos españoles</NavLink></li>
        <li><NavLink end to="/sobre-gameometro">Sobre Gameómetro</NavLink></li>
        <li><NavLink end to="/contacto">Contacto y sugerencias</NavLink></li>
        {productActions}
      </ul>
    </nav>
    <nav className="site-footer-column" aria-labelledby="site-footer-legal">
      <p className="site-footer-heading" id="site-footer-legal">Legal</p>
      <ul>
        {documents.map(([key, label]) => <li key={key}><NavLink end to={`/${key}`}>{label}</NavLink></li>)}
        {legalActions}
      </ul>
    </nav>
  </div>;
}
