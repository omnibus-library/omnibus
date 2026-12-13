import type { APIResponse } from "@playwright/test";
import type { Audience, NewClub } from "../data/clubs";
import { BaseRequests } from "./BaseRequests";

/** The club calls a spec seeds and cleans up with, as whoever owns the context. */
export class ClubsRequests extends BaseRequests {
  /** Creates a club the caller owns; the body is the club, with its `id`. */
  postClub(club: NewClub): Promise<APIResponse> {
    return this.post("/api/clubs", club);
  }

  deleteClub(id: number): Promise<APIResponse> {
    return this.delete(`/api/clubs/${id}`);
  }

  postInvitation(clubId: number, userId: number): Promise<APIResponse> {
    return this.post(`/api/clubs/${clubId}/invitations`, { user_id: userId });
  }

  /** Accepts or declines the caller's invitation to the club. */
  postAnswer(clubId: number, accept: boolean): Promise<APIResponse> {
    return this.post(`/api/club-invitations/${clubId}`, { accept });
  }

  postBook(clubId: number, bookUuid: string): Promise<APIResponse> {
    return this.post(`/api/clubs/${clubId}/books`, { book_uuid: bookUuid });
  }

  /** The caller's view of the club's notes: unlocked ones and the count ahead. */
  getNotes(clubId: number): Promise<APIResponse> {
    return this.get(`/api/clubs/${clubId}/notes`);
  }

  /** Gives one of the caller's highlights an audience. */
  putAudience(highlightId: number, audience: Audience): Promise<APIResponse> {
    return this.put(`/api/highlights/${highlightId}/audience`, audience);
  }
}
