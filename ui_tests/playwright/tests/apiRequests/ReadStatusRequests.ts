import type { APIResponse } from "@playwright/test";
import { legacyStatus, type ReadStatus } from "../data/readStatus";
import { BaseRequests } from "./BaseRequests";

/** A book's read status and reads, read and set as whoever owns the context. */
export class ReadStatusRequests extends BaseRequests {
  /** The record, or `null` when the reader has never opened the book. */
  getReadStatus(bookUuid: string): Promise<APIResponse> {
    return this.get(`/api/read-status/${bookUuid}`);
  }

  putReadStatus(bookUuid: string, status: ReadStatus): Promise<APIResponse> {
    return this.put("/api/read-status", {
      book_uuid: bookUuid,
      reading_status: status,
      status: legacyStatus(status),
    });
  }

  /** The reader's reads of the book, newest first. */
  getReads(bookUuid: string): Promise<APIResponse> {
    return this.get(`/api/read-status/${bookUuid}/reads`);
  }

  deleteRead(id: number): Promise<APIResponse> {
    return this.delete(`/api/reads/${id}`);
  }
}
