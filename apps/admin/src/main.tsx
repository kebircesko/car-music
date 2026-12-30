import React, { useEffect, useState } from "react";
import { createRoot } from "react-dom/client";
import type { Song, Playlist, Tokens } from "../../../packages/shared/index";
import { api, errorText, loggedIn, setTokens } from "./api";
import "./style.css";
import { PhoneOffers } from "./PhoneOffers";
import { SendToCar } from "./SendToCar";
import { DeviceScreen, BackupScreen, BulkEditor } from "./LibraryTools";
const bytes = (n: number) =>
  new Intl.NumberFormat("sq", { maximumFractionDigits: 1 }).format(
    n / 1024 / 1024,
  ) + " MB";
const duration = (n: number) =>
  `${Math.floor(n / 60)}:${String(Math.floor(n % 60)).padStart(2, "0")}`;
function App() {
  const [signed, setSigned] = useState(loggedIn());
  const [user, setUser] = useState("admin"),
    [password, setPassword] = useState("");
  const [songs, setSongs] = useState<Song[]>([]),
    [lists, setLists] = useState<Playlist[]>([]),
    [total, setTotal] = useState(0),
    [size, setSize] = useState(0),
    [version, setVersion] = useState(0);
  const [search, setSearch] = useState(""),
    [tab, setTab] = useState("library"),
    [error, setError] = useState(""),
    [loadError, setLoadError] = useState(""),
    [message, setMessage] = useState("");
  const [done, setDone] = useState(0),
    [queued, setQueued] = useState(0);
  const [remember, setRemember] = useState(true);
  const [bulk, setBulk] = useState(false);
  const [cover, setCover] = useState<File | null>(null);
  const [uploading, setUploading] = useState(false),
    [progress, setProgress] = useState(0),
    [selected, setSelected] = useState<Set<string>>(new Set()),
    [editing, setEditing] = useState<Song | null>(null);
  const [listName, setListName] = useState(""),
    [editList, setEditList] = useState<string | null>(null),
    [busy, setBusy] = useState(false);
  async function load() {
    try {
      const items: Song[] = [];
      let offset = 0;
      let count = 0;
      do {
        const { data } = await api.get<{
          items: Song[];
          total: number;
          totalBytes: number;
          version: number;
        }>("/songs", { params: { limit: 500, offset } });
        items.push(...data.items);
        count = data.total;
        offset += data.items.length;
        setTotal(data.total);
        setSize(data.totalBytes);
        setVersion(data.version);
        if (!data.items.length) break;
      } while (offset < count);
      setSongs(items);
      setLists((await api.get<Playlist[]>("/playlists")).data);
      setLoadError("");
    } catch (e) {
      setLoadError(errorText(e));
    }
  }
  useEffect(() => {
    if (signed) void load();
    const expired = () => setSigned(false);
    window.addEventListener("session-expired", expired);
    return () => window.removeEventListener("session-expired", expired);
  }, [signed]);
  async function login(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError("");
    setLoadError("");
    try {
      setTokens(
        (await api.post<Tokens>("/auth/login", { username: user, password }))
          .data,
        remember,
      );
      setPassword("");
      setSigned(true);
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  }
  function stage(files: FileList | File[] | null) {
    if (!files || uploading) return;
    const batch = Array.from(files);
    if (!batch.length) return;
    if (
      batch.length > 1000 ||
      batch.some((f) => !/\.mp3$/i.test(f.name) || f.size > 100 * 1024 * 1024)
    ) {
      setError("Zgjidh deri në 1.000 MP3, maksimumi 100 MB secila.");
      return;
    }
    setError("");
    void upload(batch);
  }
  async function upload(files: FileList | File[] | null) {
    if (!files || uploading) return;
    const batch = Array.from(files);
    if (!batch.length) return;
    setUploading(true);
    setProgress(0);
    setDone(0);
    setQueued(batch.length);
    setError("");
    setMessage("");
    // Small batches: progress per song, and one bad file or dropped connection
    // does not lose the whole upload.
    const size = 5;
    let added = 0,
      existing = 0;
    const problems: string[] = [];
    for (let i = 0; i < batch.length; i += size) {
      const part = batch.slice(i, i + size);
      const form = new FormData();
      part.forEach((f) => form.append("files", f));
      try {
        const { data } = await api.post("/songs/upload", form, {
          onUploadProgress: (e) =>
            setProgress(e.total ? Math.round((e.loaded / e.total) * 100) : 0),
        });
        for (const x of data.uploaded as { duplicate: boolean }[])
          x.duplicate ? existing++ : added++;
        for (const x of data.rejected as { filename: string; error: string }[])
          problems.push(`${x.filename}: ${x.error}`);
      } catch (e) {
        problems.push(`${part.map((f) => f.name).join(", ")}: ${errorText(e)}`);
      }
      setDone(Math.min(i + size, batch.length));
    }
    setMessage(
      `✓ ${added} këngë të reja u shtuan${existing ? ` · ${existing} ekzistonin` : ""}. Android-i i merr në sinkronizimin e radhës.`,
    );
    if (problems.length) setError(problems.join("\n"));
    setUploading(false);
    await load();
  }
  async function saveSong(e: React.FormEvent) {
    e.preventDefault();
    if (!editing) return;
    setBusy(true);
    try {
      await api.patch(`/songs/${editing.id}`, {
        title: editing.title,
        artist: editing.artist,
        album: editing.album,
      });
      if (cover) {
        const form = new FormData();
        form.append("artwork", cover);
        await api.post(`/songs/${editing.id}/artwork`, form);
      }
      setCover(null);
      setEditing(null);
      await load();
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  }
  async function deleteSong(song: Song) {
    if (
      !confirm(
        `Hiqe “${song.title}” nga serveri? Kopja në Android ruhet derisa ta fshish vetë.`,
      )
    )
      return;
    try {
      await api.delete(`/songs/${song.id}`);
      setSelected((prev) => {
        const copy = new Set(prev);
        copy.delete(song.id);
        return copy;
      });
      await load();
    } catch (e) {
      setError(errorText(e));
    }
  }
  async function saveList(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true);
    try {
      const body = { name: listName, songIds: [...selected] };
      if (editList) await api.patch(`/playlists/${editList}`, body);
      else await api.post("/playlists", body);
      setEditList(null);
      setListName("");
      setSelected(new Set());
      await load();
      setMessage("Lista u ruajt.");
    } catch (e) {
      setError(errorText(e));
    } finally {
      setBusy(false);
    }
  }
  const visible = songs.filter((s) =>
    `${s.title} ${s.artist}`
      .toLocaleLowerCase()
      .includes(search.toLocaleLowerCase()),
  );
  if (!signed)
    return (
      <main className="login">
        <div className="brand">
          ♫ <span>Car Music</span>
        </div>
        <p>Biblioteka jote. Në çdo udhëtim.</p>
        <form onSubmit={login}>
          <label>
            Përdoruesi
            <input
              autoComplete="username"
              value={user}
              onChange={(e) => setUser(e.target.value)}
              required
            />
          </label>
          <label>
            Fjalëkalimi
            <input
              type="password"
              autoComplete="current-password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              required
            />
          </label>
          <label className="remember">
            <input
              type="checkbox"
              checked={remember}
              onChange={(e) => setRemember(e.target.checked)}
            />
            Më mbaj të kyçur në këtë kompjuter
          </label>
          <button disabled={busy}>
            {busy ? "Duke u lidhur…" : "Hyr në panel"}
          </button>
        </form>
        {error && (
          <p role="alert" className="error">
            {error}
          </p>
        )}
      </main>
    );
  return (
    <div className="shell">
      <aside>
        <div className="brand">
          ♫ <span>Car Music</span>
        </div>
        <p className="muted">ADMINISTRIMI</p>
        <nav>
          <button
            className={tab === "library" ? "active" : ""}
            onClick={() => setTab("library")}
          >
            ♫ Biblioteka
          </button>
          <button
            className={tab === "playlists" ? "active" : ""}
            onClick={() => setTab("playlists")}
          >
            ☷ Listat e këngëve
          </button>
          <button
            className={tab === "devices" ? "active" : ""}
            onClick={() => setTab("devices")}
          >
            ▣ Pajisjet
          </button>
          <button
            className={tab === "backup" ? "active" : ""}
            onClick={() => setTab("backup")}
          >
            ↓ Backup / Restore
          </button>
        </nav>
        <div className="aside-bottom">
          <p className="muted">
            Muzika që ngarkon këtu
            <br />
            sinkronizohet në Android.
          </p>
          <button
            onClick={() => {
              setTokens(null);
              setSigned(false);
              setSongs([]);
            }}
          >
            Dil nga llogaria
          </button>
        </div>
      </aside>
      <main>
        <header>
          <div>
            <p className="eyebrow">HAPËSIRA JOTE MUZIKORE</p>
            <h1>
              {
                {
                  library: "Biblioteka",
                  playlists: "Listat e këngëve",
                  devices: "Pajisjet",
                  backup: "Backup / Restore",
                }[tab]
              }
            </h1>
          </div>
          <button className="secondary" onClick={() => void load()}>
            Rifresko
          </button>
        </header>
        <section className="stats">
          <article>
            <span>Këngë</span>
            <strong>{total}</strong>
          </article>
          <article>
            <span>Hapësira aktive</span>
            <strong>{bytes(size)}</strong>
          </article>
          <article>
            <span>Versioni i manifestit</span>
            <strong>{version}</strong>
          </article>
        </section>
        {(error || loadError) && (
          <div className="error" role="alert">
            {[loadError, error].filter(Boolean).join("\n")}
            <button
              onClick={() => {
                setError("");
                setLoadError("");
              }}
            >
              Mbyll
            </button>
          </div>
        )}
        {message && (
          <p className="success" role="status">
            {message}
          </p>
        )}
        {(tab === "library" || tab === "devices") && (
          <>
            <SendToCar />
            <PhoneOffers onAdded={() => void load()} />
          </>
        )}
        {tab === "library" && (
          <section
            className="upload"
            onDragOver={(e) => e.preventDefault()}
            onDrop={(e) => {
              e.preventDefault();
              stage(e.dataTransfer.files);
            }}
          >
            <div className="upload-icon">↑</div>
            <h2>Shto muzikë për udhëtimin</h2>
            <p>
              Tërhiq MP3-të këtu ose kliko butonin. Ngarkimi nis menjëherë; të
              dyfishtat kapërcehen vetë.
            </p>
            <label className={`file-button ${uploading ? "disabled" : ""}`}>
              {uploading ? "Duke ngarkuar…" : "Zgjidh skedarët MP3"}
              <input
                type="file"
                multiple
                accept=".mp3,audio/mpeg"
                disabled={uploading}
                onChange={(e) => {
                  stage(e.target.files);
                  e.target.value = "";
                }}
              />
            </label>
            {uploading && (
              <div>
                <progress
                  value={done * 100 + progress * Math.min(5, queued - done)}
                  max={queued * 100}
                />
                <p>
                  {done} / {queued} këngë të ngarkuara
                  {progress === 100 ? " · Serveri po verifikon…" : ""}
                </p>
              </div>
            )}
          </section>
        )}
        {tab === "devices" && <DeviceScreen />}
        {tab === "backup" && <BackupScreen onRestored={load} />}
        {tab === "playlists" && (
          <>
            <section className="panel">
              <h2>{editList ? "Ndrysho listën" : "Krijo listë"}</h2>
              <form className="list-form" onSubmit={saveList}>
                <input
                  placeholder="Emri i listës"
                  value={listName}
                  maxLength={100}
                  onChange={(e) => setListName(e.target.value)}
                  required
                />
                <span>{selected.size} këngë të zgjedhura</span>
                <button disabled={busy}>Ruaj listën</button>
                {editList && (
                  <button
                    type="button"
                    className="secondary"
                    onClick={() => {
                      setEditList(null);
                      setListName("");
                      setSelected(new Set());
                    }}
                  >
                    Anulo
                  </button>
                )}
              </form>
              <p className="muted">
                Zgjidh këngët në tabelën më poshtë; renditja ruhet sipas
                zgjedhjes.
              </p>
            </section>
            <section className="list-grid">
              {lists.map((p) => (
                <article className="panel" key={p.id}>
                  <h3>{p.name}</h3>
                  <p>{p.songIds.length} këngë</p>
                  <button
                    onClick={() => {
                      setEditList(p.id);
                      setListName(p.name);
                      setSelected(new Set(p.songIds));
                    }}
                  >
                    Ndrysho
                  </button>{" "}
                  <button
                    className="secondary"
                    onClick={async () => {
                      if (!confirm(`Fshi listën “${p.name}”?`)) return;
                      try {
                        await api.delete(`/playlists/${p.id}`);
                        await load();
                      } catch (e) {
                        setError(errorText(e));
                      }
                    }}
                  >
                    Fshi
                  </button>
                </article>
              ))}
            </section>
          </>
        )}
        {(tab === "library" || tab === "playlists") && (
          <section className="panel">
            {tab === "library" && selected.size > 0 && (
              <div className="selection-bar">
                <strong>{selected.size} këngë të zgjedhura</strong>
                <button onClick={() => setBulk(true)}>Ndrysho së bashku</button>
                <button
                  className="secondary"
                  onClick={() => setSelected(new Set())}
                >
                  Pastro zgjedhjen
                </button>
              </div>
            )}
            <div className="table-header">
              <h2>
                {tab === "playlists" ? "Zgjidh këngët" : "Të gjitha këngët"}
              </h2>
              <input
                aria-label="Kërko këngë"
                placeholder="Kërko titull ose artist…"
                value={search}
                onChange={(e) => setSearch(e.target.value)}
              />
            </div>
            <div className="table-scroll">
              <table>
                <thead>
                  <tr>
                    <th>
                      <input
                        type="checkbox"
                        aria-label="Zgjidh të gjitha këngët e dukshme"
                        checked={
                          visible.length > 0 &&
                          visible.every((s) => selected.has(s.id))
                        }
                        onChange={(e) =>
                          setSelected((prev) => {
                            const next = new Set(prev);
                            visible.forEach((s) =>
                              e.target.checked
                                ? next.add(s.id)
                                : next.delete(s.id),
                            );
                            return next;
                          })
                        }
                      />
                    </th>
                    <th>Kënga / Artisti</th>
                    <th>Albumi</th>
                    <th>Kohëzgjatja</th>
                    <th>Madhësia</th>
                    <th>Veprime</th>
                  </tr>
                </thead>
                <tbody>
                  {visible.map((s) => (
                    <tr key={s.id}>
                      <td>
                        <input
                          type="checkbox"
                          aria-label={`Zgjidh ${s.title}`}
                          checked={selected.has(s.id)}
                          onChange={(e) =>
                            setSelected((prev) => {
                              const next = new Set(prev);
                              if (e.target.checked) next.add(s.id);
                              else next.delete(s.id);
                              return next;
                            })
                          }
                        />
                      </td>
                      <td>
                        <strong>{s.title}</strong>
                        <small>{s.artist}</small>
                      </td>
                      <td>{s.album || "—"}</td>
                      <td>{duration(s.duration)}</td>
                      <td>{bytes(s.size)}</td>
                      <td>
                        <button
                          className="text-button"
                          onClick={() => {
                            setCover(null);
                            setEditing({ ...s });
                          }}
                        >
                          Ndrysho
                        </button>
                        <button
                          className="text-button danger"
                          onClick={() => void deleteSong(s)}
                        >
                          Hiq
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            {visible.length === 0 && (
              <p className="empty">
                {songs.length
                  ? "Nuk u gjet asnjë këngë."
                  : "Ngarko MP3-të e para për të filluar."}
              </p>
            )}
          </section>
        )}
        {bulk && (
          <BulkEditor
            ids={[...selected]}
            lists={lists}
            onCancel={() => setBulk(false)}
            onDone={async () => {
              setBulk(false);
              setSelected(new Set());
              await load();
              setMessage("Ndryshimet u ruajtën.");
            }}
          />
        )}
        {editing && (
          <div className="overlay">
            <section
              role="dialog"
              aria-modal="true"
              aria-label="Ndrysho këngën"
              className="modal"
            >
              <h2>Ndrysho këngën</h2>
              <form onSubmit={saveSong}>
                {(["title", "artist", "album"] as const).map((field, i) => (
                  <label key={field}>
                    {["Titulli", "Artisti", "Albumi"][i]}
                    <input
                      value={editing[field]}
                      maxLength={300}
                      required={field === "title"}
                      onChange={(e) =>
                        setEditing({ ...editing, [field]: e.target.value })
                      }
                    />
                  </label>
                ))}
                <label>
                  Kopertina (PNG/JPEG, deri 2 MB)
                  <input
                    type="file"
                    accept="image/png,image/jpeg"
                    onChange={(e) => setCover(e.target.files?.[0] ?? null)}
                  />
                </label>
                <button disabled={busy}>Ruaj ndryshimet</button>{" "}
                <button
                  type="button"
                  className="secondary"
                  onClick={() => setEditing(null)}
                >
                  Anulo
                </button>
              </form>
            </section>
          </div>
        )}
        <footer>
          Car Music · Bibliotekë private · Shkarkime me verifikim SHA-256
        </footer>
      </main>
    </div>
  );
}
createRoot(document.getElementById("root")!).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>,
);
