/**
 * A highlight's audience writes, one in flight at a time. The server replaces the audience on each
 * request, so two at once would land in whichever order they ran: quick ticks in a card's menu wait
 * behind the write out, and only the newest of them is sent once it lands.
 */
import { type AudienceChoice, sameAudience } from "../../api";

/** What the writer does with the server: sends one write, and hears how a run of them ended. */
export type AudienceIo = {
  send: (id: number, choice: AudienceChoice) => Promise<unknown>;
  /** A highlight's run is over: `stored` is what the server holds, and `error` the write it refused. */
  settled: (id: number, stored: AudienceChoice, error: Error | null) => void;
};

/** Asks for `choice` on highlight `id`, whose stored audience is `from`; `onRefused` hears what is stored if it fails. */
export type WantAudience = (
  id: number,
  from: AudienceChoice,
  choice: AudienceChoice,
  onRefused: (stored: AudienceChoice) => void,
) => void;

type Lane = {
  stored: AudienceChoice;
  queued: AudienceChoice | null;
  refused: ((stored: AudienceChoice) => void)[];
};

/** A writer that keeps each highlight to one audience write in flight, coalescing what is asked meanwhile. */
export function audienceWriter(io: AudienceIo): WantAudience {
  const lanes = new Map<number, Lane>();
  const run = async (id: number, lane: Lane, first: AudienceChoice) => {
    let next: AudienceChoice | null = first;
    while (next) {
      try {
        await io.send(id, next);
      } catch (error) {
        // What was asked meanwhile is dropped: it built on the choice the server refused.
        lanes.delete(id);
        io.settled(id, lane.stored, error as Error);
        for (const tell of lane.refused) tell(lane.stored);
        return;
      }
      lane.stored = next;
      const queued: AudienceChoice | null = lane.queued;
      lane.queued = null;
      next = queued && !sameAudience(queued, lane.stored) ? queued : null;
    }
    lanes.delete(id);
    io.settled(id, lane.stored, null);
  };
  return (id, from, choice, onRefused) => {
    const lane = lanes.get(id);
    if (lane) {
      lane.queued = choice;
      lane.refused.push(onRefused);
      return;
    }
    const fresh: Lane = { stored: from, queued: null, refused: [onRefused] };
    lanes.set(id, fresh);
    void run(id, fresh, choice);
  };
}
