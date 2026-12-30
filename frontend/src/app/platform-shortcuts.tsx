import { NavLink } from "react-router-dom";

import { platformCataloguePath } from "../features/platform-catalogue/platform-catalogue-search";
import { featuredPlatforms, PLATFORMS_PATH } from "../features/platforms/platform-context";
import { SelectIcon } from "../shared/ui/select-icon";

/**
 * Direct catalogue entries shared by the desktop and phone menus.
 */
export function PlatformShortcuts() {
  return (
    <div className="platform-shortcuts">
      <ul className="platform-shortcuts-list">
        {featuredPlatforms.map(platform => (
          <li key={platform.key}>
            <NavLink end className="account-option platform-shortcut" to={platformCataloguePath(platform.key)}>
              <SelectIcon name={platform.logo} />
              <span>{platform.name}</span>
            </NavLink>
          </li>
        ))}
      </ul>
      <NavLink end className="account-option platform-shortcuts-all" to={PLATFORMS_PATH}>
        Ver todas las plataformas <span aria-hidden="true">→</span>
      </NavLink>
    </div>
  );
}
