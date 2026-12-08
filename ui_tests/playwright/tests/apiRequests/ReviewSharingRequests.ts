import type { APIResponse } from "@playwright/test";
import { BaseRequests } from "./BaseRequests";

/** The public reviews switch and the list of shared reviews, which are server-wide; needs an admin. */
export class ReviewSharingRequests extends BaseRequests {
  getLinks(): Promise<APIResponse> {
    return this.get("/api/settings/review-links");
  }

  postLinks(enabled: boolean): Promise<APIResponse> {
    return this.post("/api/settings/review-links", { enabled });
  }
}
