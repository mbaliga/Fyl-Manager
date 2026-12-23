/**
 * The small part of the File System API that Fylz uses. A real folder (showDirectoryPicker) and the browser's private
 * storage (navigator.storage.getDirectory) both implement it, and vfs/mem.ts implements it in memory.
 */
export interface WritableLike {
  write(data: Uint8Array | Blob): Promise<void>;
  close(): Promise<void>;
  abort?(reason?: unknown): Promise<void>;
}
export interface FHandle {
  readonly kind: "file";
  readonly name: string;
  getFile(): Promise<File>;
  createWritable?(opts?: { keepExistingData?: boolean }): Promise<WritableLike>;
  move?(parent: DHandle, name: string): Promise<void>;
}
export interface DHandle {
  readonly kind: "directory";
  readonly name: string;
  getDirectoryHandle(name: string, opts?: { create?: boolean }): Promise<DHandle>;
  getFileHandle(name: string, opts?: { create?: boolean }): Promise<FHandle>;
  removeEntry(name: string, opts?: { recursive?: boolean }): Promise<void>;
  entries(): AsyncIterable<[string, FHandle | DHandle]>;
  isSameEntry?(other: DHandle | FHandle): Promise<boolean>;
  queryPermission?(o: { mode: "read" | "readwrite" }): Promise<PermissionState>;
  requestPermission?(o: { mode: "read" | "readwrite" }): Promise<PermissionState>;
}

/** Receives the bytes of a file being written, in order. */
export interface Sink { write(chunk: Uint8Array): Promise<void> }
export type Producer = (sink: Sink) => Promise<void>;

export const isNotFound = (e: unknown) => (e as Error)?.name === "NotFoundError" || (e as Error)?.name === "TypeMismatchError";
