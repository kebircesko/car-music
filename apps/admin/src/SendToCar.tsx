import { useEffect, useState } from "react";
import { api, errorText } from "./api";
type Target = {
  id: string;
  name: string;
  downloadedSongs: number;
  totalSongs: number;
  online: boolean;
  state: "waiting" | "sending" | "done" | null;
};
function status(t: Target) {
  if (t.state === "waiting")
    return t.online
      ? "Po niset…"
      : "Në pritje: niset vetë sapo të hapet Car Music (0.16.0 ose më i ri) në kerr, në të njëjtin hotspot.";
  if (t.state === "sending")
    return `Po dërgohet… ${t.downloadedSongs} / ${t.totalSongs} këngë${t.online ? "" : " · lidhja u ndërpre, vazhdon vetë kur të kthehet"}`;
  if (t.state === "done")
    return `✓ U dërgua · ${t.downloadedSongs} këngë në pajisje`;
  return t.online ? "E lidhur" : "Jo e lidhur tash";
}
export function SendToCar() {
  const [targets, setTargets] = useState<Target[]>([]);
  const [error, setError] = useState("");
  async function load() {
    try {
      setTargets((await api.get<Target[]>("/push")).data);
    } catch {
      // The library itself reports connection problems.
    }
  }
  useEffect(() => {
    void load();
    const timer = setInterval(() => void load(), 3000);
    return () => clearInterval(timer);
  }, []);
  async function send(deviceId: string, cancel = false) {
    try {
      await api.post("/push", { deviceId, cancel });
      setError("");
      await load();
    } catch (e) {
      setError(errorText(e));
    }
  }
  return (
    <section className="panel phone-offer">
      <h2>Dërgo në kerr</h2>
      <p className="muted">
        {targets.length
          ? "Dërgon këngët dhe listat që i mungojnë pajisjes."
          : "Ende s’ka pajisje. Te Pajisjet shtyp “Lidh autoradion” dhe lidhe një herë me kod."}
      </p>
      {targets.map((t) => (
        <div className="send-row" key={t.id}>
          <div>
            <strong>{t.name}</strong>
            <br />
            <small className="muted" role="status">
              {status(t)}
            </small>
          </div>
          {t.state === "waiting" ? (
            <button className="secondary" onClick={() => void send(t.id, true)}>
              Anulo
            </button>
          ) : (
            <button onClick={() => void send(t.id)}>
              {t.state === "sending" ? "Dërgo prapë" : "Dërgo"}
            </button>
          )}
        </div>
      ))}
      {error && <p className="error">{error}</p>}
    </section>
  );
}
