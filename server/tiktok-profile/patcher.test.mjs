// Regression test for the OBX patcher port: the committed clip is patched and
// compared byte for byte with the output of the reference implementation
// (tiktok-lossless-upload, MIT). Run with: node --test patcher.test.mjs
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { patchMp4 } from "./patcher.js";

const REFERENCE_COMMENT = "Patched by https://git.buwryy.net/buwryy/tiktok-lossless-upload";
const clip = readFileSync(new URL("./test/clip.mp4", import.meta.url));
const expected = readFileSync(new URL("./test/clip.patched.mp4", import.meta.url));

test("OBX output matches the reference implementation byte for byte", () => {
  const out = patchMp4(new Uint8Array(clip), REFERENCE_COMMENT);
  assert.deepEqual(Buffer.from(out), expected);
});

test("a comment is written into the movie metadata", () => {
  const out = Buffer.from(patchMp4(new Uint8Array(clip), "hello"));
  assert.ok(out.includes(Buffer.from("hello")));
});

test("fragmented input is refused instead of corrupted", () => {
  const broken = Buffer.from(clip);
  broken.write("moof", 4, "latin1");
  assert.throws(() => patchMp4(new Uint8Array(broken)));
});

function children(buf, start, end) {
  const out = [];
  let pos = start;
  while (pos + 8 <= end) {
    const size = buf.readUInt32BE(pos);
    if (size === 1) { pos += 16; continue; }
    if (size === 0 || size > end - pos) break;
    out.push({ name: buf.toString("latin1", pos + 4, pos + 8), start: pos, end: pos + size });
    pos += size;
  }
  return out;
}

function find(buf, path, start, end) {
  for (const b of children(buf, start, end)) {
    if (b.name === path[0]) {
      if (path.length === 1) return b;
      const found = find(buf, path.slice(1), b.start + 8, b.end);
      if (found) return found;
    }
  }
  return null;
}

test("moov-first keeps chunk offsets inside the relocated mdat", () => {
  const out = Buffer.from(patchMp4(new Uint8Array(clip), "layout-test", {
    layout: "moov-first",
    normalizeFtyp: true,
    stripMetadata: true,
  }));
  const tops = children(out, 0, out.length);
  const moov = tops.find((b) => b.name === "moov");
  const mdat = tops.find((b) => b.name === "mdat");
  assert.ok(moov, "moov present");
  assert.ok(mdat, "mdat present");
  assert.ok(tops.indexOf(moov) < tops.indexOf(mdat), "moov precedes mdat");
  assert.equal(out.toString("latin1", 8, 12), "mp42", "ftyp normalized");

  const mdatHeader = out.readUInt32BE(mdat.start) === 1 ? 16 : 8;
  const mdatStart = mdat.start + mdatHeader;
  const tracks = children(out, moov.start + 8, moov.end).filter((b) => b.name === "trak");
  assert.ok(tracks.length >= 2, "video and audio tracks");
  for (const track of tracks) {
    const stbl = find(out, ["mdia", "minf", "stbl"], track.start + 8, track.end);
    assert.ok(stbl, "stbl");
    const offsets = find(out, ["stco"], stbl.start + 8, stbl.end) || find(out, ["co64"], stbl.start + 8, stbl.end);
    assert.ok(offsets, "chunk offsets");
    const wide = offsets.name === "co64";
    const count = out.readUInt32BE(offsets.start + 12);
    for (let i = 0; i < count; i++) {
      const offset = wide ? Number(out.readBigUInt64BE(offsets.start + 16 + i * 8)) : out.readUInt32BE(offsets.start + 16 + i * 4);
      assert.ok(offset >= mdatStart && offset < mdat.end, `chunk ${i} inside mdat`);
    }
  }
});
