import { describe, expect, it, vi } from "vitest";
import {
  type AudienceChoice,
  clubAudience,
  EVERYONE,
  ONLY_ME,
} from "../../api";
import { audienceWriter } from "./audienceWrites";

/** A writer whose sends wait until the test answers them, in the order it chooses. */
function heldWriter() {
  const sent: { choice: AudienceChoice; answer: (ok: boolean) => void }[] = [];
  const settled = vi.fn();
  const want = audienceWriter({
    send: (_id, choice) =>
      new Promise((resolve, reject) => {
        sent.push({
          choice,
          answer: (ok) => (ok ? resolve(null) : reject(new Error("refused"))),
        });
      }),
    settled,
  });
  /** Answers the `i`th send and lets the writer act on it. */
  const answer = async (i: number, ok = true) => {
    sent[i]?.answer(ok);
    await new Promise((settle) => setTimeout(settle, 0));
  };
  return { want, sent, settled, answer };
}

const BOTH = clubAudience(1, 2);
const A = clubAudience(1);

describe("audienceWriter", () => {
  it("sends quick ticks one at a time and stores the last", async () => {
    const { want, sent, settled, answer } = heldWriter();
    want(7, BOTH, A, vi.fn());
    want(7, BOTH, ONLY_ME, vi.fn());
    // The second waits behind the first rather than racing it.
    expect(sent.map((s) => s.choice)).toEqual([A]);
    await answer(0);
    expect(sent.map((s) => s.choice)).toEqual([A, ONLY_ME]);
    expect(settled).not.toHaveBeenCalled();
    await answer(1);
    expect(settled).toHaveBeenCalledExactlyOnceWith(7, ONLY_ME, null);
  });

  it("sends only the newest of the ticks made while one is out", async () => {
    const { want, sent, settled, answer } = heldWriter();
    want(7, BOTH, A, vi.fn());
    want(7, BOTH, EVERYONE, vi.fn());
    want(7, BOTH, ONLY_ME, vi.fn());
    await answer(0);
    await answer(1);
    expect(sent.map((s) => s.choice)).toEqual([A, ONLY_ME]);
    expect(settled).toHaveBeenCalledExactlyOnceWith(7, ONLY_ME, null);
  });

  it("skips a queued tick that asks for what was just stored", async () => {
    const { want, sent, settled, answer } = heldWriter();
    want(7, BOTH, A, vi.fn());
    want(7, BOTH, EVERYONE, vi.fn());
    want(7, BOTH, A, vi.fn());
    await answer(0);
    expect(sent).toHaveLength(1);
    expect(settled).toHaveBeenCalledExactlyOnceWith(7, A, null);
  });

  it("keeps different highlights apart", () => {
    const { want, sent } = heldWriter();
    want(7, BOTH, A, vi.fn());
    want(8, ONLY_ME, EVERYONE, vi.fn());
    expect(sent.map((s) => s.choice)).toEqual([A, EVERYONE]);
  });

  it("drops the queued tick when a write fails and reports what is stored", async () => {
    const { want, sent, settled, answer } = heldWriter();
    const first = vi.fn();
    const second = vi.fn();
    want(7, BOTH, A, first);
    want(7, BOTH, ONLY_ME, second);
    await answer(0, false);
    expect(sent).toHaveLength(1);
    expect(settled).toHaveBeenCalledExactlyOnceWith(7, BOTH, expect.any(Error));
    expect(first).toHaveBeenCalledWith(BOTH);
    expect(second).toHaveBeenCalledWith(BOTH);
  });

  it("reports the last stored audience when a later write fails", async () => {
    const { want, settled, answer } = heldWriter();
    const refused = vi.fn();
    want(7, BOTH, A, refused);
    want(7, BOTH, ONLY_ME, refused);
    await answer(0);
    await answer(1, false);
    expect(settled).toHaveBeenCalledExactlyOnceWith(7, A, expect.any(Error));
    expect(refused).toHaveBeenCalledWith(A);
  });

  it("starts afresh after a run settles", async () => {
    const { want, sent, answer } = heldWriter();
    want(7, BOTH, A, vi.fn());
    await answer(0);
    want(7, A, EVERYONE, vi.fn());
    expect(sent.map((s) => s.choice)).toEqual([A, EVERYONE]);
  });
});
