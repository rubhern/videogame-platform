import type { RouteObject } from "react-router-dom";

import type { DocumentKey } from "./legal-pages";

/** Legal pages are their own chunk (#656): their long texts never weigh on a first visit elsewhere. */
function legalRoute(document: DocumentKey): RouteObject {
  return {
    path: document,
    lazy: async () => {
      const { LegalPage } = await import("./legal-pages");
      return { Component: () => <LegalPage document={document} /> };
    },
  };
}

export function legalRoutes(): RouteObject[] {
  return [legalRoute("privacidad"), legalRoute("condiciones"), legalRoute("aviso-legal"), legalRoute("cookies")];
}
