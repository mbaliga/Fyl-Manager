import type { DHandle, FHandle, WritableLike } from "./handles";

const err = (name: string, msg: string) => new DOMException(msg, name);

export class MemFile implements FHandle {
  readonly kind = "file" as const;
  data: Blob = new Blob([]);
  mtime = Date.now();
  constructor(public name: string, readonly hooks: MemHooks) {}
  async getFile(): Promise<File> {
    return new File([this.data], this.name, { lastModified: this.mtime, type: this.data.type });
  }
  async createWritable(): Promise<WritableLike> {
    const parts: BlobPart[] = [];
    return {
      write: async (d) => { await this.hooks.onWrite?.(this.name); parts.push(d instanceof Blob ? d : (d.slice() as BlobPart)); },
      close: async () => { this.data = new Blob(parts); this.mtime = Date.now(); },
      abort: async () => { parts.length = 0; },
    };
  }
}

/** Test hooks: throw from here to imitate a full disk or a lost drive. */
export interface MemHooks { onWrite?(name: string): void | Promise<void>; onRemove?(name: string): void | Promise<void> }

/** An in-memory folder, used where the browser gives no private storage (for example a private window). */
export class MemDir implements DHandle {
  readonly kind = "directory" as const;
  readonly children = new Map<string, MemDir | MemFile>();
  constructor(public name = "", readonly hooks: MemHooks = {}) {}
  async getDirectoryHandle(name: string, o: { create?: boolean } = {}): Promise<MemDir> {
    const c = this.children.get(name);
    if (c instanceof MemDir) return c;
    if (c) throw err("TypeMismatchError", `${name} is a file`);
    if (!o.create) throw err("NotFoundError", `${name} not found`);
    const d = new MemDir(name, this.hooks);
    this.children.set(name, d);
    return d;
  }
  async getFileHandle(name: string, o: { create?: boolean } = {}): Promise<MemFile> {
    const c = this.children.get(name);
    if (c instanceof MemFile) return c;
    if (c) throw err("TypeMismatchError", `${name} is a folder`);
    if (!o.create) throw err("NotFoundError", `${name} not found`);
    const f = new MemFile(name, this.hooks);
    this.children.set(name, f);
    return f;
  }
  async removeEntry(name: string, o: { recursive?: boolean } = {}): Promise<void> {
    await this.hooks.onRemove?.(name);
    const c = this.children.get(name);
    if (!c) throw err("NotFoundError", `${name} not found`);
    if (c instanceof MemDir && c.children.size && !o.recursive) throw err("InvalidModificationError", `${name} is not empty`);
    this.children.delete(name);
  }
  async *entries(): AsyncIterable<[string, MemDir | MemFile]> {
    for (const e of [...this.children]) yield e;
  }
}
