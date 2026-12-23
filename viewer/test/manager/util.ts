import { MemDir, type MemHooks } from "../../src/manager/vfs/mem";
import { Volume } from "../../src/manager/vfs/volume";
import type { Ref } from "../../src/manager/ops/ops";
import { fixtureBytes } from "../util";

export const mem = (id = "a", hooks: MemHooks = {}) => new Volume(id, id, "memory", new MemDir("", hooks));
export const put = async (v: Volume, path: string, text: string | Uint8Array = path) => {
  const dir = path.includes("/") ? path.slice(0, path.lastIndexOf("/")) : "";
  await v.mkdir(dir);
  await v.write(path, new Blob([text as BlobPart]));
};
export const fixture = (n: string) => new File([fixtureBytes(n) as BlobPart], n);
export const ref = (vol: Volume, path: string, dir = false): Ref => ({ vol, path, dir });
/** Everything in a place as "path" → text, folders as "path/" → "". */
export async function dump(v: Volume, dir = "", own = false): Promise<Record<string, string>> {
  const out: Record<string, string> = {};
  for (const e of await v.list(dir, own)) {
    if (e.dir) { out[e.path + "/"] = ""; Object.assign(out, await dump(v, e.path, own)); } else out[e.path] = await (await v.file(e.path)).text();
  }
  return out;
}
