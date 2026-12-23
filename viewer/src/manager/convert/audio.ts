/** 16-bit PCM in a RIFF header. */
export function wav(channels: Float32Array[], rate: number): Blob {
  const n = channels[0]?.length ?? 0, ch = channels.length, bytes = n * ch * 2;
  if (bytes > 0xffffffff - 44) throw new Error("it is too long for a WAV file");
  const h = new DataView(new ArrayBuffer(44)), s = (o: number, t: string) => { for (let i = 0; i < 4; i++) h.setUint8(o + i, t.charCodeAt(i)); };
  s(0, "RIFF"); h.setUint32(4, 36 + bytes, true); s(8, "WAVE"); s(12, "fmt "); h.setUint32(16, 16, true); h.setUint16(20, 1, true); h.setUint16(22, ch, true);
  h.setUint32(24, rate, true); h.setUint32(28, rate * ch * 2, true); h.setUint16(32, ch * 2, true); h.setUint16(34, 16, true); s(36, "data"); h.setUint32(40, bytes, true);
  const parts: BlobPart[] = [h.buffer];
  for (let at = 0; at < n; at += 1 << 18) {
    const len = Math.min(1 << 18, n - at), out = new Int16Array(len * ch);
    for (let c = 0; c < ch; c++) { const src = channels[c]!; for (let i = 0; i < len; i++) { const v = Math.max(-1, Math.min(1, src[at + i]!)); out[i * ch + c] = v < 0 ? v * 0x8000 : v * 0x7fff; } }
    parts.push(out);
  }
  return new Blob(parts, { type: "audio/wav" });
}
export async function toWav(f: File): Promise<Blob> {
  let rate = 44100, seconds: number | undefined;
  try { const { parseBlob } = await import("music-metadata"); const m = (await parseBlob(f, { duration: true, skipCovers: true })).format; rate = m.sampleRate ?? rate; seconds = m.duration; } catch { /* decode anyway */ }
  if (seconds && seconds > 3 * 3600) throw new Error("it is longer than 3 hours, which is more than a browser tab can hold");
  if (rate < 8000 || rate > 96000) rate = 48000;
  let b: AudioBuffer;
  try { b = await new OfflineAudioContext(1, 1, rate).decodeAudioData(await f.arrayBuffer()); } catch { throw new Error("this browser can't play it"); }
  return wav(Array.from({ length: b.numberOfChannels }, (_, i) => b.getChannelData(i)), b.sampleRate);
}
