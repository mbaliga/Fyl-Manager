// @vitest-environment jsdom
import { expect, it } from "vitest";
import { h, render } from "preact";
import { createStore, useStore } from "../../src/lib/store";

it("a change between the first render and the subscription is not lost", async () => {
  const s = createStore({ n: 0 }), host = document.createElement("div");
  const View = () => h("p", null, String(useStore(s).n));
  render(h(View, null), host);
  s.set({ n: 1 }); // before Preact has run the effect that subscribes
  await expect.poll(() => host.textContent).toBe("1");
});
