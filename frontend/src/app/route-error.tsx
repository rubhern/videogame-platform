import { useDocumentTitle } from "../shared/browser/use-document-title";
import { reloadDocument } from "../shared/browser/navigate";

/**
 * Replaces a route whose code did not arrive or whose screen threw. The server already answered 200
 * with the page's own metadata, so the screen itself tells crawlers not to index what they see;
 * React removes the tag with the screen. Both ways out load a new document: the router keeps a
 * failed route failed, and only a new document names the current release's chunks.
 */
export function RouteError() {
  useDocumentTitle("Error de carga · Gameómetro");
  return (
    <div className="page-container page-section">
      <meta name="robots" content="noindex" />
      <div className="notice notice-danger" role="alert">
        <p className="notice-kicker">Error de carga</p>
        <h1>No hemos podido abrir esta página</h1>
        <p>
          Puede que haya fallado la conexión o que haya una versión nueva de Gameómetro. Recarga la
          página para volver a intentarlo.
        </p>
        <div className="notice-actions">
          <button className="button button-danger" type="button" onClick={reloadDocument}>
            Recargar la página
          </button>
          <a className="button" href="/">Volver al inicio</a>
        </div>
      </div>
    </div>
  );
}
