declare module "mammoth/mammoth.browser" {
  const mammoth: {
    convertToHtml(input: { arrayBuffer: ArrayBuffer }, options?: unknown): Promise<{ value: string; messages: { type: string; message: string }[] }>;
    convertToMarkdown(input: { arrayBuffer: ArrayBuffer }, options?: unknown): Promise<{ value: string; messages: { type: string; message: string }[] }>;
    extractRawText(input: { arrayBuffer: ArrayBuffer }): Promise<{ value: string; messages: { type: string; message: string }[] }>;
  };
  export default mammoth;
}
declare module "*.mjs?url" { const url: string; export default url; }
declare module "libheif-js/wasm-bundle" {
  interface HeifImage { get_width(): number; get_height(): number; display(target: { data: Uint8ClampedArray; width: number; height: number }, cb: (r: unknown) => void): void }
  const libheif: { HeifDecoder: new () => { decode(data: Uint8Array): HeifImage[] } };
  export default libheif;
}
declare module "occt-import-js" {
  interface OcctMesh {
    name?: string; color?: number[];
    attributes: { position: { array: ArrayLike<number> }; normal?: { array: ArrayLike<number> } };
    index: { array: ArrayLike<number> };
  }
  interface OcctResult { success: boolean; root: { name: string; meshes: number[]; children: OcctResult["root"][] }; meshes: OcctMesh[] }
  interface Occt { ReadStepFile(content: Uint8Array, params: Record<string, unknown> | null): OcctResult }
  const init: (opts?: { locateFile?: (f: string) => string }) => Promise<Occt>;
  export default init;
}
