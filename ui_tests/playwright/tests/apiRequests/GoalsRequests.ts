import type { APIResponse } from "@playwright/test";
import { BaseRequests } from "./BaseRequests";

type DailyGoal = { kind: "pages" | "minutes"; target: number | null };

// The browser's pinned UTC clock; left off, the server files the goal on the
// reader's last session offset, a different year around New Year.
const UTC_CLOCK = "utc_offset_minutes=0";

/** The reading goals of the context's user; a null target clears one. */
export class GoalsRequests extends BaseRequests {
  putAnnualGoal(body: { target: number | null }): Promise<APIResponse> {
    return this.put(`/api/stats/goal?${UTC_CLOCK}`, body);
  }

  putDailyGoals(body: DailyGoal): Promise<APIResponse> {
    return this.put(`/api/stats/goal/daily?${UTC_CLOCK}`, body);
  }

  /** Clears the annual goal, then the daily pages and minutes goals. */
  async clearAll(): Promise<APIResponse[]> {
    return [
      await this.putAnnualGoal({ target: null }),
      await this.putDailyGoals({ kind: "pages", target: null }),
      await this.putDailyGoals({ kind: "minutes", target: null }),
    ];
  }
}
