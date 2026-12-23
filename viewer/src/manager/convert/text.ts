import MarkdownIt from "markdown-it";
import type { Out, Source } from "./index";
import { renamed, stemOf } from "./index";

const esc = (s: string) => s.replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]!);
/** One file that opens anywhere, with nothing to load from elsewhere. */
export const page = (title: string, body: string) => `<!doctype html>
<html>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${esc(title)}</title>
<style>
:root{color-scheme:light dark}
body{font:17px/1.65 system-ui,sans-serif;max-width:44rem;margin:3rem auto;padding:0 1.25rem;overflow-wrap:anywhere}
img{max-width:100%;height:auto}pre{overflow:auto;padding:1rem;background:color-mix(in srgb,currentColor 7%,transparent);border-radius:12px}
code{font-family:ui-monospace,monospace;font-size:.92em}table{border-collapse:collapse}td,th{padding:.4rem .8rem .4rem 0;text-align:left;border-bottom:1px solid color-mix(in srgb,currentColor 18%,transparent)}
blockquote{margin-left:0;padding-left:1.25rem;opacity:.75}
</style>
</head>
<body>
${body}</body>
</html>
`;
export async function markdownToHtml(s: Source): Promise<Out[]> {
  const md = new MarkdownIt({ html: false, linkify: true });
  const text = (await s.file.text()).replace(/^\uFEFF/, "").replace(/^---\n[\s\S]*?\n---\n/, "");
  const title = /^#\s+(.+)$/m.exec(text)?.[1]?.replace(/[*_`]/g, "") ?? stemOf(s.name);
  return [{ name: renamed(s.name, "html"), data: new Blob([page(title, md.render(text))], { type: "text/html" }) }];
}
export async function fromWord(s: Source, to: string): Promise<Out[]> {
  const m = (await import("mammoth/mammoth.browser")).default, input = { arrayBuffer: await s.file.arrayBuffer() };
  if (to === "txt") return [{ name: renamed(s.name, "txt"), data: new Blob([(await m.extractRawText(input)).value], { type: "text/plain" }) }];
  if (to === "md") return [{ name: renamed(s.name, "md"), data: new Blob([(await m.convertToMarkdown(input)).value], { type: "text/markdown" }) }];
  const { sanitizeHtml } = await import("../../core/security");
  return [{ name: renamed(s.name, "html"), data: new Blob([page(stemOf(s.name), sanitizeHtml((await m.convertToHtml(input)).value) + "\n")], { type: "text/html" }) }];
}
