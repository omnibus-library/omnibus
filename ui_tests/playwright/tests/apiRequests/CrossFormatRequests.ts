import type { APIResponse } from "@playwright/test";
import { BaseRequests } from "./BaseRequests";

/** A book's link between its ebook and audio, as whoever owns the context. */
export class CrossFormatRequests extends BaseRequests {
  /** Confirms the link in sequence mode, which turns follow on. */
  postLink(bookUuid: string): Promise<APIResponse> {
    return this.post(`/api/books/${bookUuid}/cross-format-link`, {
      book_uuid: bookUuid,
      mode: "sequence",
    });
  }

  /** Confirms the link with each audio file a full narration and `primaryFileId` the one read along with. */
  postNarrationsLink(
    bookUuid: string,
    primaryFileId: number,
  ): Promise<APIResponse> {
    return this.post(`/api/books/${bookUuid}/cross-format-link`, {
      book_uuid: bookUuid,
      mode: "narrations",
      primary_book_file_id: primaryFileId,
    });
  }

  /** Where the newer reading position maps onto the audio, as the player asks. */
  getAudioResume(bookUuid: string): Promise<APIResponse> {
    return this.get(`/api/books/${bookUuid}/cross-format-resume?target=audio`);
  }

  postUnlink(bookUuid: string): Promise<APIResponse> {
    return this.delete(`/api/books/${bookUuid}/cross-format-link`);
  }

  /** Flips follow on a linked book, keeping the link. */
  postFollow(bookUuid: string, enabled: boolean): Promise<APIResponse> {
    return this.post(`/api/books/${bookUuid}/cross-format-follow`, {
      enabled,
    });
  }
}
