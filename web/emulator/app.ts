/* The app on the emulator, asked through the test receiver of the build types "debug" and "e2e". */
import { allOutput, APP, parseStatus } from "../src/tablet/parse";
import type { Tablet } from "../src/tablet/tablet";
import { openEmulator } from "./tcp";

export class Emulator {
  tablet!: Tablet;

  async open(): Promise<void> {
    this.tablet = await openEmulator();
  }

  async ask(command: string): Promise<string> {
    const output = allOutput(await this.tablet.shell(["am", "broadcast", "-n", `${APP}/.E2eReceiver`, "--es", "do", command]));
    return /result=1, data="(.*)"/s.exec(output)?.[1] ?? "";
  }
  async status(): Promise<ReturnType<typeof parseStatus>> {
    return parseStatus(allOutput(await this.tablet.shell(["content", "read", "--uri", `content://${APP}.setup/status`])));
  }

  /** The tablet ends the connection when it locks USB, and the test receiver brings it back some seconds later. */
  async reopened(ready: () => Promise<boolean>, seconds = 150): Promise<void> {
    const end = Date.now() + seconds * 1000;
    let problem: unknown = "not ready";
    for (;;) {
      try {
        if (await ready()) return;
      } catch (error) {
        problem = error;
        await this.tablet.close().catch(() => undefined);
        this.tablet = await openEmulator().catch(() => this.tablet);
      }
      if (Date.now() > end) throw new Error(`the emulator is not back: ${String(problem)}`);
      await new Promise((resolve) => setTimeout(resolve, 2000));
    }
  }
}
