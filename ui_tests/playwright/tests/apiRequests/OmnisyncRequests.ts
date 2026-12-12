import type { APIResponse } from "@playwright/test";
import type { OmnisyncAudioSource } from "../data/omnisync";
import { BaseRequests } from "./BaseRequests";

/** A book's word-by-word map and the server-wide switch; the writes need an admin's context. */
export class OmnisyncRequests extends BaseRequests {
  getStatus(bookUuid: string): Promise<APIResponse> {
    return this.get(`/api/books/${bookUuid}/omnisync`);
  }

  getChoices(bookUuid: string): Promise<APIResponse> {
    return this.get(`/api/books/${bookUuid}/omnisync/choices`);
  }

  /** Queues a map for one EPUB file and one audio source. */
  postGenerate(
    bookUuid: string,
    ebookFileId: number,
    audio: OmnisyncAudioSource,
  ): Promise<APIResponse> {
    return this.post(`/api/books/${bookUuid}/omnisync`, {
      ebook_file_id: ebookFileId,
      audio,
    });
  }

  /** Removes the book's map and stops any run for it. */
  deleteMap(bookUuid: string): Promise<APIResponse> {
    return this.delete(`/api/books/${bookUuid}/omnisync`);
  }

  getSettings(): Promise<APIResponse> {
    return this.get("/api/admin/omnisync");
  }

  /** Turns Omnisync on (installing the model) or off (dropping the queue). */
  putEnabled(enabled: boolean): Promise<APIResponse> {
    return this.put("/api/admin/omnisync", { enabled });
  }
}
