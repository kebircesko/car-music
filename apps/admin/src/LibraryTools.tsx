import { useEffect, useState } from "react";
import { api, errorText } from "./api";
import type { DeviceStatus, Playlist } from "../../../packages/shared/index";
const size = (n: number) => `${(n / 1024 / 1024).toFixed(1)} MB`;
const date = (s: string | null) =>
  s ? new Date(s).toLocaleString("sq") : "Ende pa sinkronizim të përfunduar";
function PairPanel() {
  const [code, setCode] = useState(""),
    [left, setLeft] = useState(0),
    [error, setError] = useState("");
  useEffect(() => {
    if (left <= 0) return;
    const timer = setTimeout(() => setLeft(left - 1), 1000);
    return () => clearTimeout(timer);
  }, [left]);
  async function create() {
    try {
      const { data } = await api.post<{ code: string; seconds: number }>(
        "/pair",
      );
      setCode(data.code);
      setLeft(data.seconds);
      setError("");
    } catch (e) {
      setError(errorText(e));
    }
  }
  return (
    <section className="panel">
      <h2>Lidh autoradion</h2>
      <p className="muted">
        Lidhi laptopin dhe autoradion në të njëjtin Wi-Fi ose hotspot. Në
        aplikacion hap Cilësimet → Cilësimet dhe shkruaj kodin.
      </p>
      {left > 0 && (
        <p>
          <strong style={{ fontSize: 44, letterSpacing: 10 }}>{code}</strong>
          <br />
          <small className="muted">
            Vlen edhe {Math.floor(left / 60)}:
            {String(left % 60).padStart(2, "0")} · përdoret vetëm një herë
          </small>
        </p>
      )}
      {error && <p className="error">{error}</p>}
      <button onClick={() => void create()}>
        {left > 0 ? "Kod i ri" : "Lidh autoradion"}
      </button>
    </section>
  );
}
export function DeviceScreen() {
  return (
    <>
      <PairPanel />
      <DeviceList />
    </>
  );
}
function DeviceList() {
  const [devices, setDevices] = useState<DeviceStatus[]>([]),
    [error, setError] = useState("");
  useEffect(() => {
    let live = true;
    const load = async () => {
      try {
        const { data } = await api.get<DeviceStatus[]>("/devices");
        if (live) {
          setDevices(data);
          setError("");
        }
      } catch (e) {
        if (live) setError(errorText(e));
      }
    };
    void load();
    const timer = setInterval(() => void load(), 15000);
    return () => {
      live = false;
      clearInterval(timer);
    };
  }, []);
  return (
    <section className="panel">
      <h2>Pajisjet e lidhura</h2>
      <p className="muted">
        Gjendja e fundit e raportuar nga aplikacioni. Pajisjet offline nuk
        raportojnë derisa të lidhen me serverin.
      </p>
      {error && <p className="error">{error}</p>}
      {!devices.length && (
        <p className="empty">
          Hape APK-në e re dhe lidhe me serverin për ta parë pajisjen këtu.
        </p>
      )}
      <div className="list-grid">
        {devices.map((d) => (
          <article className="device-card" key={d.id}>
            <h3>{d.name}</h3>
            <p className="muted">
              Car Music {d.appVersion} · Android API {d.androidVersion}
            </p>
            <strong>
              {d.downloadedSongs} / {d.totalSongs} këngë në pajisje
            </strong>
            <progress
              max={Math.max(d.totalSongs, 1)}
              value={d.downloadedSongs}
            />
            <p>
              {size(d.downloadedBytes)} / {size(d.totalBytes)}
            </p>
            <small>
              Sinkronizimi i fundit: {date(d.lastSyncAt)}
              <br />
              Raportimi i fundit: {date(d.lastSeenAt)}
            </small>
          </article>
        ))}
      </div>
    </section>
  );
}
export function BackupScreen({
  onRestored,
}: {
  onRestored: () => Promise<void>;
}) {
  const [busy, setBusy] = useState(false),
    [progress, setProgress] = useState(0),
    [message, setMessage] = useState(""),
    [error, setError] = useState("");
  async function backup() {
    try {
      const { data } = await api.post<{ url: string }>("/backups/ticket");
      const link = document.createElement("a");
      link.href = data.url;
      document.body.append(link);
      link.click();
      link.remove();
      setMessage(
        "Shkarkimi i backup-it filloi. Ruaje ZIP-in në një vend tjetër.",
      );
    } catch (e) {
      setError(errorText(e));
    }
  }
  async function restore(file: File) {
    if (
      !confirm(
        "Rikthe këtë backup? Këngët/listat e backup-it do të bashkohen me bibliotekën. Metadata dhe listat me të njëjtin identifikues do të rikthehen nga backup-i; këngët e tjera nuk fshihen.",
      )
    )
      return;
    setBusy(true);
    setError("");
    setProgress(0);
    try {
      const body = new FormData();
      body.append("backup", file);
      const { data } = await api.post("/backups/restore", body, {
        onUploadProgress: (e) =>
          setProgress(e.total ? Math.round((e.loaded / e.total) * 100) : 0),
      });
      setMessage(
        `U rikthyen ${data.restoredSongs} këngë dhe ${data.restoredPlaylists} lista.`,
      );
      await onRestored();
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <section className="panel">
      <h2>Backup / Restore</h2>
      <p className="muted">
        ZIP-i përmban MP3-të, kopertinat, informacionin dhe listat. Fjalëkalimet
        dhe kredencialet nuk përfshihen.
      </p>
      <div className="tool-actions">
        <button onClick={() => void backup()} disabled={busy}>
          ↓ Shkarko backup
        </button>
        <label className={`file-button ${busy ? "disabled" : ""}`}>
          ↑ Rikthe backup
          <input
            type="file"
            accept=".zip,application/zip"
            disabled={busy}
            onChange={(e) => {
              const file = e.target.files?.[0];
              if (file) void restore(file);
              e.target.value = "";
            }}
          />
        </label>
      </div>
      {busy && (
        <>
          <progress max={100} value={progress} />
          <p>
            {progress}%{" "}
            {progress === 100
              ? "· Duke verifikuar dhe rikthyer bibliotekën…"
              : ""}
          </p>
        </>
      )}
      {message && <p className="success">{message}</p>}
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      <p className="muted">
        Pas rikthimit në laptop të ri, konfiguro llogarinë e serverit dhe lidhe
        APK-në me adresën e re.
      </p>
    </section>
  );
}
export function BulkEditor({
  ids,
  lists,
  onDone,
  onCancel,
}: {
  ids: string[];
  lists: Playlist[];
  onDone: () => Promise<void>;
  onCancel: () => void;
}) {
  const [artist, setArtist] = useState(""),
    [album, setAlbum] = useState(""),
    [artistEnabled, setArtistEnabled] = useState(false),
    [albumEnabled, setAlbumEnabled] = useState(false),
    [listId, setListId] = useState(""),
    [mode, setMode] = useState("add"),
    [busy, setBusy] = useState(false),
    [error, setError] = useState("");
  async function save(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError("");
    try {
      await api.patch("/songs/bulk", {
        songIds: ids,
        ...(artistEnabled ? { artist } : {}),
        ...(albumEnabled ? { album } : {}),
        ...(listId ? { playlistIds: [listId], playlistMode: mode } : {}),
      });
      await onDone();
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  }
  return (
    <div className="overlay">
      <section
        className="modal"
        role="dialog"
        aria-modal="true"
        aria-label="Ndrysho shumë këngë"
      >
        <h2>Ndrysho {ids.length} këngë</h2>
        <form onSubmit={save}>
          <label className="check-label">
            <input
              type="checkbox"
              checked={artistEnabled}
              onChange={(e) => setArtistEnabled(e.target.checked)}
            />
            Ndrysho artistin
          </label>
          <input
            placeholder="Artisti"
            maxLength={300}
            disabled={!artistEnabled}
            value={artist}
            onChange={(e) => setArtist(e.target.value)}
          />
          <label className="check-label">
            <input
              type="checkbox"
              checked={albumEnabled}
              onChange={(e) => setAlbumEnabled(e.target.checked)}
            />
            Ndrysho albumin
          </label>
          <input
            placeholder="Albumi (mund të lihet bosh)"
            maxLength={300}
            disabled={!albumEnabled}
            value={album}
            onChange={(e) => setAlbum(e.target.value)}
          />
          <select value={listId} onChange={(e) => setListId(e.target.value)}>
            <option value="">Pa ndryshim të listave</option>
            {lists.map((p) => (
              <option key={p.id} value={p.id}>
                {p.name}
              </option>
            ))}
          </select>
          {listId && (
            <select value={mode} onChange={(e) => setMode(e.target.value)}>
              <option value="add">Shto këngët në listë</option>
              <option value="remove">Hiqi këngët nga lista</option>
            </select>
          )}
          {error && <p className="error">{error}</p>}
          <div className="tool-actions">
            <button
              disabled={busy || (!artistEnabled && !albumEnabled && !listId)}
            >
              Ruaj ndryshimet
            </button>
            <button
              className="secondary"
              type="button"
              disabled={busy}
              onClick={onCancel}
            >
              Anulo
            </button>
          </div>
        </form>
      </section>
    </div>
  );
}
