import test from "node:test";
import assert from "node:assert/strict";
import {validateAudio} from "../src/service.js";

function frames(count) {
  const bytes = new Uint8Array(count * 8);
  for (let i = 0; i < count; i++) bytes.set([255, 241, 88, 64, 1, 31, 252, 0], i * 8);
  return bytes;
}
test("AAC duration is measured from frames and bounded to two minutes", () => {
  assert.equal(validateAudio(frames(24)), 1024);
  assert.throws(() => validateAudio(frames(3000)));
  assert.throws(() => validateAudio(frames(1)));
});
test("AAC rejects malformed headers, truncated frames and trailing data", () => {
  const invalid = frames(24); invalid[0] = 0;
  assert.throws(() => validateAudio(invalid));
  assert.throws(() => validateAudio(frames(24).subarray(0, 190)));
  const trailing = new Uint8Array(193); trailing.set(frames(24));
  assert.throws(() => validateAudio(trailing));
});
