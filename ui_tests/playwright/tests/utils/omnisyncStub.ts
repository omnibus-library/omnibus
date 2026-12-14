import { existsSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { join } from "node:path";

/**
 * Steers the stub aligner (`tools/omnisync-stub.mjs`) the server runs, through
 * control files in `OMNISYNC_STUB_DIR`, which the server's stub reads too.
 * Each control names a run by its first audio file's stem.
 */
export class OmnisyncStub {
  constructor(private readonly dir: string) {}

  /** Makes a run of `stem` stop at 50% until released. */
  hold(stem: string): void {
    writeFileSync(join(this.dir, `hold-${stem}`), "");
  }

  release(stem: string): void {
    rmSync(join(this.dir, `hold-${stem}`), { force: true });
  }

  /** Makes a run of `stem` report this share of its text matched. */
  reportCoverage(stem: string, share: number): void {
    writeFileSync(join(this.dir, `coverage-${stem}`), String(share));
  }

  /** Makes a run of `stem` report this share of its audio matched. */
  reportAudio(stem: string, share: number): void {
    writeFileSync(join(this.dir, `audio-${stem}`), String(share));
  }

  /** Drops every hold and share, so the next run goes straight through. */
  clear(): void {
    if (!existsSync(this.dir)) return;
    for (const name of readdirSync(this.dir)) {
      if (/^(hold|coverage|audio)-/.test(name)) {
        rmSync(join(this.dir, name), { force: true });
      }
    }
  }
}
