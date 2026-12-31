import { useEffect, useState } from "react";
import { api } from "@j/components/chat/parity/kit";

type Film = { title: string; status: "pending" | "done" | "partial" | "failed"; clips: string[]; scenes: unknown[] };

/** A film made by make_film: its clips play one after another. While scenes are
 * still being made it looks again every 20 seconds. */
export function FilmPlayer({ id }: { id: string }) {
  const [film, setFilm] = useState<Film | null>(null);
  const [clip, setClip] = useState(0);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let timer = 0;
    let stopped = false;
    const load = async () => {
      try {
        const r = await api<{ film: Film }>(`/api/films/${id}`);
        if (stopped) return;
        setFilm(r.film);
        if (r.film.status === "pending") timer = window.setTimeout(load, 20_000);
      } catch {
        if (!stopped) setFailed(true);
      }
    };
    void load();
    return () => {
      stopped = true;
      clearTimeout(timer);
    };
  }, [id]);

  if (failed) return <span className="text-muted-foreground">This film is not available.</span>;
  if (!film) return <span className="text-muted-foreground">Loading film…</span>;
  const src = film.clips[clip];
  return (
    <span className="my-2 block">
      {src && (
        <video
          key={src}
          src={src}
          controls
          autoPlay={clip > 0}
          preload="metadata"
          aria-label={`${film.title}, clip ${clip + 1} of ${film.clips.length}`}
          className="max-h-72 max-w-full rounded-lg"
          onEnded={() => setClip((c) => (c + 1 < film.clips.length ? c + 1 : c))}
        />
      )}
      <span role="status" className="mt-1 block text-sm text-muted-foreground">
        {film.title}: {film.clips.length} of {film.scenes.length} scenes ready
        {film.status === "pending" ? ", still working…" : ""}
      </span>
    </span>
  );
}
