/* Why a step on the tablet failed. */
import type { AppProblem } from "../tablet/parse";
import { ConnectionError } from "../tablet/tablet";

export type FailureCode =
  // the connection
  | "disconnected" | "timeout" | "connection" | "otherTablet"
  // check
  | "oldAndroid" | "accounts" | "users" | "hasOwner" | "unreadable"
  // install
  | "installSignature" | "installDowngrade" | "installStorage" | "installBlocked" | "installDamaged" | "installOther"
  // owner
  | "ownerProvisioned" | "ownerPermission" | "ownerOther"
  // rights, config, finish
  | "rights" | "noAnswer" | "protocol" | "refusedFiles" | "leftoverFiles" | "notStored" | "alreadyFinished" | "refused"
  | "internal";

export class StepFailure extends Error {
  readonly code: FailureCode;
  /** Text of the tablet for a report. Never holds account names or anything of the configuration. */
  readonly output: string;
  /** What the app says about the files. */
  readonly problems: AppProblem[];
  constructor(code: FailureCode, output = "", problems: AppProblem[] = []) {
    super(code);
    this.code = code;
    this.output = output.slice(0, 2000);
    this.problems = problems;
  }
}

/** The failure behind whatever was thrown. */
export function failureOf(error: unknown): StepFailure {
  if (error instanceof StepFailure) return error;
  if (error instanceof ConnectionError) {
    return new StepFailure(error.problem === "disconnected" || error.problem === "timeout" ? error.problem : "connection");
  }
  return new StepFailure("internal", error instanceof Error ? error.name : "");
}
