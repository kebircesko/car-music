import { useEffect, useRef, useState } from "react";
import { api, errorText } from "./api";
type OfferSong = {
  key: string;
  title: string;
  artist: string;
  size: number;
  queued: boolean;
  error: string | null;
};
type Offer = {
  deviceId: string;
  name: string;
  online: boolean;
  total: number;
  songs: OfferSong[];
};
const megabytes = (n: number) => `${(n / 1024 / 1024).toFixed(1)} MB`;
/** Asks whether songs found on a connected phone should be added to the library. */
export function PhoneOffers({ onAdded }: { onAdded: () => void }) {
  const [offers, setOffers] = useState<Offer[]>([]);
  const [hidden, setHidden] = useState<Record<string, number>>({});
  const missing = useRef<Record<string, number>>({});
  const added = useRef(onAdded);
  added.current = onAdded;
  async function load() {
    try {
      const { data } = await api.get<Offer[]>("/phone/offers");
      setOffers(data);
      let fewer = false;
      for (const o of data) {
        if (o.songs.length < (missing.current[o.deviceId] ?? 0)) fewer = true;
        missing.current[o.deviceId] = o.songs.length;
      }
      if (fewer) added.current();
    } catch {
      // The library itself reports connection problems.
    }
  }
  useEffect(() => {
    void load();
    const timer = setInterval(() => void load(), 4000);
    return () => clearInterval(timer);
  }, []);
  return (
    <>
      {offers
        .filter(
          (o) =>
            o.songs.some((s) => s.queued) ||
            (o.online &&
              o.songs.length > 0 &&
              hidden[o.deviceId] !== o.songs.length),
        )
        .map((o) => (
          <OfferPanel
            key={o.deviceId}
            offer={o}
            reload={load}
            hide={() => setHidden({ ...hidden, [o.deviceId]: o.songs.length })}
          />
        ))}
    </>
  );
}
function OfferPanel({
  offer,
  reload,
  hide,
}: {
  offer: Offer;
  reload: () => Promise<void>;
  hide: () => void;
}) {
  const [choosing, setChoosing] = useState(false),
    [chosen, setChosen] = useState<Set<string>>(new Set()),
    [error, setError] = useState("");
  const queued = offer.songs.filter((s) => s.queued);
  const free = offer.songs.filter((s) => !s.queued);
  const failed = free.filter((s) => s.error);
  async function request(keys: string[], cancel = false) {
    try {
      await api.post("/phone/request", {
        deviceId: offer.deviceId,
        keys,
        cancel,
      });
      setChosen(new Set());
      setChoosing(false);
      setError("");
      await reload();
    } catch (e) {
      setError(errorText(e));
    }
  }
  const toggle = (key: string) => {
    const next = new Set(chosen);
    if (!next.delete(key)) next.add(key);
    setChosen(next);
  };
  return (
    <section className="panel phone-offer">
      {queued.length > 0 ? (
        <>
          <h2>Po vijnë këngët nga “{offer.name}”</h2>
          <p className="muted">
            Mbeten {queued.length} këngë.{" "}
            {offer.online
              ? "Mbaje Car Music të hapur në telefon."
              : "Telefoni u shkëput: hape Car Music në telefon që të vazhdojë."}
          </p>
          <button className="secondary" onClick={() => void request([], true)}>
            Ndalo
          </button>
        </>
      ) : (
        <>
          <h2>
            “{offer.name}” ka {free.length} këngë që s’janë në bibliotekë
          </h2>
          <p className="muted">A don me i ngarku?</p>
          <div className="phone-actions">
            <button onClick={() => void request(free.map((s) => s.key))}>
              Ngarko të gjitha
            </button>
            <button
              className="secondary"
              onClick={() => setChoosing(!choosing)}
            >
              {choosing ? "Mbyll listën" : "Zgjidh këngët"}
            </button>
            <button className="secondary" onClick={hide}>
              Jo tash
            </button>
          </div>
          {choosing && (
            <>
              <ul className="phone-songs">
                {free.map((s) => (
                  <li key={s.key}>
                    <label>
                      <input
                        type="checkbox"
                        checked={chosen.has(s.key)}
                        onChange={() => toggle(s.key)}
                      />
                      <span>
                        {s.title}
                        <small className="muted">
                          {" "}
                          {s.artist} · {megabytes(s.size)}
                        </small>
                      </span>
                    </label>
                  </li>
                ))}
              </ul>
              <button
                disabled={!chosen.size}
                onClick={() => void request([...chosen])}
              >
                Ngarko {chosen.size} këngë
              </button>
            </>
          )}
        </>
      )}
      {failed.length > 0 && (
        <p className="error">
          {failed.length} këngë nuk u pranuan:{" "}
          {failed
            .slice(0, 3)
            .map((s) => `${s.title} (${s.error})`)
            .join(", ")}
        </p>
      )}
      {error && <p className="error">{error}</p>}
    </section>
  );
}
