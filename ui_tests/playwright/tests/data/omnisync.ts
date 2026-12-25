/** Which audio a map covers, as the routes send it. */
export type OmnisyncAudioSource = { all: true } | { file: number };

/** A book's word-by-word status, `GET /api/books/{uuid}/omnisync`, as far as the specs read it. */
export type OmnisyncStatus = {
  state:
    | "none"
    | "queued"
    | "running"
    | "ready"
    | "stale"
    | "failed"
    | "unsupported_language";
  request?: { state: "queued" | "running" | "failed"; reason?: string | null };
  can_generate: boolean;
};

/** One choice of `GET /api/books/{uuid}/omnisync/choices`. */
export type OmnisyncChoices = {
  ebooks: { book_file_id: number; label: string }[];
  audio: { source: OmnisyncAudioSource; label?: string | null }[];
};

/** The admin view, `GET /api/admin/omnisync`, as far as the specs read it. */
export type OmnisyncSettings = {
  enabled: boolean;
  model: {
    status: "missing" | "downloading" | "installed" | "failed";
    error?: string | null;
  };
  queued: number;
};

/** A file of a reserved book: its id and the name the dialog and the sync row show. */
export type OmnisyncFile = { id: number; label: string };

/** A reserved book with the files the Omnisync specs pick. */
export type OmnisyncBook = { uuid: string; ebook: OmnisyncFile };

/** `WORD_BOOK` once its second narration is merged in. */
export type NarratedBook = OmnisyncBook & {
  narrationA: OmnisyncFile;
  narrationB: OmnisyncFile;
};

/** `QUEUE_BOOK`, with its one narration. */
export type QueueBook = OmnisyncBook & { narration: OmnisyncFile };

/** A cross-format resume onto the audio, `GET /api/books/{uuid}/cross-format-resume?target=audio`. */
export type AudioResume = {
  state: string;
  candidate?: {
    audio_position_seconds?: number | null;
    book_file_id?: number | null;
    word_matched?: boolean | null;
    confidence: string;
  } | null;
};
