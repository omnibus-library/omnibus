import { describe, expect, it } from "vitest";
import {
  type AudienceChoice,
  clubAudience,
  EVERYONE,
  ONLY_ME,
  sameAudience,
} from "../../api";
import {
  audienceIncludes,
  audienceLabel,
  audienceShortLabel,
  audienceSpokenLabel,
  toggleAudience,
} from "./audience";

const SUNDAY = { id: 1, name: "Sunday Readers" };
const OWLS = { id: 2, name: "Night Owls" };
const CLUBS = [SUNDAY, OWLS];

/** Ticks each choice in turn, starting from `from`. */
const tick = (from: AudienceChoice, ...choices: AudienceChoice[]) =>
  choices.reduce(toggleAudience, from);

describe("toggleAudience", () => {
  it("ticking a club from Only me shares with that club", () => {
    expect(tick(ONLY_ME, clubAudience(1))).toEqual(clubAudience(1));
  });

  it("ticking a club from Everyone clears Everyone", () => {
    expect(tick(EVERYONE, clubAudience(2))).toEqual(clubAudience(2));
  });

  it("ticking a second club keeps the first", () => {
    expect(tick(ONLY_ME, clubAudience(2), clubAudience(1))).toEqual(
      clubAudience(1, 2),
    );
  });

  it("unticking one of two clubs keeps the other", () => {
    expect(tick(clubAudience(1, 2), clubAudience(1))).toEqual(clubAudience(2));
  });

  it("unticking the last club falls back to Only me", () => {
    expect(tick(clubAudience(1), clubAudience(1))).toEqual(ONLY_ME);
  });

  it("ticking Everyone clears every club", () => {
    expect(tick(clubAudience(1, 2), EVERYONE)).toEqual(EVERYONE);
  });

  it("ticking Only me clears every club", () => {
    expect(tick(clubAudience(1, 2), ONLY_ME)).toEqual(ONLY_ME);
  });

  it("ticking Only me or Everyone again leaves it as it is", () => {
    expect(tick(ONLY_ME, ONLY_ME)).toEqual(ONLY_ME);
    expect(tick(EVERYONE, EVERYONE)).toEqual(EVERYONE);
  });
});

describe("audienceIncludes", () => {
  it("ticks each club picked, and Only me and Everyone only on their own", () => {
    const value = clubAudience(1, 2);
    expect(audienceIncludes(value, clubAudience(1))).toBe(true);
    expect(audienceIncludes(value, clubAudience(3))).toBe(false);
    expect(audienceIncludes(value, ONLY_ME)).toBe(false);
    expect(audienceIncludes(ONLY_ME, ONLY_ME)).toBe(true);
    expect(audienceIncludes(EVERYONE, clubAudience(1))).toBe(false);
  });
});

describe("sameAudience", () => {
  it("compares clubs as a set", () => {
    expect(sameAudience(clubAudience(2, 1), clubAudience(1, 2))).toBe(true);
    expect(sameAudience(clubAudience(1), clubAudience(1, 2))).toBe(false);
    expect(sameAudience(ONLY_ME, EVERYONE)).toBe(false);
  });
});

describe("audience labels", () => {
  it("names one club alone, and several by name with the rest counted", () => {
    expect(audienceShortLabel(clubAudience(1), CLUBS)).toBe("Sunday Readers");
    expect(audienceShortLabel(clubAudience(1, 2), CLUBS)).toBe(
      "Night Owls + 1",
    );
    expect(audienceShortLabel(EVERYONE, CLUBS)).toBe("Everyone");
  });

  it("lists every club in the full label and the spoken one", () => {
    expect(audienceLabel(clubAudience(1, 2), CLUBS)).toBe(
      "Night Owls, Sunday Readers",
    );
    expect(audienceSpokenLabel(clubAudience(1, 2), CLUBS)).toBe(
      "Night Owls and Sunday Readers",
    );
    expect(audienceSpokenLabel(ONLY_ME, CLUBS)).toBe("Only me");
  });
});
