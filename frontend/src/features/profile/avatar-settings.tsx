import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useRef, useState } from "react";
import { ReviewDialog } from "../reviews/review-dialog";
import { avatarGrounds, avatarMotifs } from "./avatar-catalogue";
import { PlayerAvatar } from "./player-avatar";
import { ProfileError } from "./profile-api";
import {
  chooseMyAvatar,
  PROFILE_SETTINGS_KEY,
  PUBLIC_PROFILES_KEY,
  removeMyAvatar,
  type PlayerAvatar as Avatar,
  type PublicProfileSettings,
} from "./public-profile-api";

function avatarError(error: Error) {
  return error instanceof ProfileError && error.status === 401
    ? "Tu sesión ha caducado. Vuelve a iniciar sesión."
    : "No se pudo guardar el avatar. Inténtalo de nuevo.";
}

/** The avatar saves on its own; whether visitors see it is a switch of the sharing form. */
export function AvatarSettings({ settings, csrfToken, onRemoved }: {
  settings: PublicProfileSettings;
  csrfToken: string;
  onRemoved: () => void;
}) {
  const client = useQueryClient();
  const [choosing, setChoosing] = useState(false);
  const chooseButton = useRef<HTMLButtonElement>(null);
  const { avatar, shareAvatar } = settings;

  function accept(result: PublicProfileSettings) {
    client.setQueryData(PROFILE_SETTINGS_KEY, result);
    void client.invalidateQueries({ queryKey: PUBLIC_PROFILES_KEY });
  }

  const choose = useMutation({
    mutationFn: (choice: Avatar) => chooseMyAvatar(choice, csrfToken),
    onSuccess: result => {
      accept(result);
      setChoosing(false);
    },
  });
  const remove = useMutation({
    mutationFn: () => removeMyAvatar(csrfToken),
    onSuccess: result => {
      accept(result);
      onRemoved();
      // The pressed button leaves with the avatar.
      chooseButton.current?.focus();
    },
  });

  return (
    <div aria-labelledby="profile-avatar" className="avatar-settings" role="group">
      <PlayerAvatar avatar={avatar} named />
      <div>
        <h3 id="profile-avatar">Avatar</h3>
        <p role="status">
          {!avatar ? "Elige una ilustración para tu perfil."
            : shareAvatar ? "Se ve junto a tu alias en tu perfil público."
              : "Solo lo ves tú. Para compartirlo, marca «Mostrar mi avatar» y guarda."}
        </p>
        <div className="public-profile-actions">
          <button className="button" ref={chooseButton} type="button"
            onClick={() => {
              choose.reset();
              remove.reset();
              setChoosing(true);
            }}>
            {avatar ? <>Cambiar <span className="sr-only">avatar</span></> : "Elegir avatar"}
          </button>
          {avatar ? (
            <button className="button" disabled={remove.isPending} type="button" onClick={() => remove.mutate()}>
              Quitar <span className="sr-only">avatar</span>
            </button>
          ) : null}
        </div>
        {remove.error ? (
          <p className="profile-feedback profile-feedback-error" role="alert">{avatarError(remove.error)}</p>
        ) : null}
      </div>
      {choosing ? (
        <AvatarDialog alias={settings.alias} busy={choose.isPending} error={choose.error} saved={avatar}
          onClose={() => setChoosing(false)} onSave={choice => choose.mutate(choice)} />
      ) : null}
    </div>
  );
}

function AvatarDialog({ alias, saved, busy, error, onClose, onSave }: {
  alias: string | undefined;
  saved: Avatar | undefined;
  busy: boolean;
  error: Error | null;
  onClose: () => void;
  onSave: (avatar: Avatar) => void;
}) {
  const [choice, setChoice] = useState<Avatar>(saved ?? { motif: "controller", ground: "ice" });

  return (
    <ReviewDialog busy={busy} title="Tu avatar" onClose={onClose} actions={
      <>
        <button className="button" disabled={busy} onClick={onClose} type="button">Cancelar</button>
        <button className="button button-primary" disabled={busy} onClick={() => onSave(choice)} type="button">
          {busy ? "Guardando…" : "Guardar avatar"}
        </button>
      </>
    }>
      <div className="avatar-preview">
        <PlayerAvatar avatar={choice} />
        <p>{alias ? <strong>@{alias}</strong> : null}<span>Así se verá en tu perfil</span></p>
      </div>
      <fieldset className="avatar-choices" disabled={busy}>
        <legend>Ilustración</legend>
        <div className="avatar-motifs">
          {avatarMotifs.map(({ id, name }) => (
            <label key={id} title={name}>
              <input checked={choice.motif === id} name="avatar-motif" type="radio"
                onChange={() => setChoice({ ...choice, motif: id })} />
              <PlayerAvatar avatar={{ ...choice, motif: id }} />
              <span className="sr-only">{name}</span>
            </label>
          ))}
        </div>
      </fieldset>
      <fieldset className="avatar-choices" disabled={busy}>
        <legend>Fondo</legend>
        <div className="avatar-grounds">
          {avatarGrounds.map(({ id, name }) => (
            <label key={id}>
              <input checked={choice.ground === id} name="avatar-ground" type="radio"
                onChange={() => setChoice({ ...choice, ground: id })} />
              <i aria-hidden="true" data-ground={id} />
              <span>{name}</span>
            </label>
          ))}
        </div>
      </fieldset>
      {error ? <p className="profile-feedback profile-feedback-error" role="alert">{avatarError(error)}</p> : null}
    </ReviewDialog>
  );
}
