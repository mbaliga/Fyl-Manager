import { render } from "preact";
import type { Session } from "../core/session";
import { Manager } from "./state";
import { ManagerApp } from "./ui/App";
import "./manager.css";

/** Starts the file manager in `host`. Loaded on demand by the shell, and only in the standalone web app. */
export function start(session: Session, host: HTMLElement): { shown(on: boolean): void; manager: Manager } {
  document.documentElement.dataset.fylz = "web";
  const m = new Manager(session), draw = (on: boolean) => render(<ManagerApp m={m} shown={on} />, host);
  if (m.s.theme !== "auto") m.setTheme(m.s.theme);
  matchMedia("(prefers-color-scheme: dark)").addEventListener("change", () => { if (m.s.theme === "auto") m.setTheme("auto"); });
  const hook = (window as unknown as { __fv?: { manager?: Manager } }).__fv; // for the e2e tests, like the session
  if (hook) hook.manager = m;
  draw(true);
  void m.start().catch((e) => m.fail(e));
  return { shown: draw, manager: m };
}
