import { createPublicKey, verify } from "node:crypto";
import { Buffer } from "node:buffer";

// Offline issuer's public key. Its private key remains in the offline issuer.
const issuer = createPublicKey({
  key: Buffer.from("MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEMugXYbtd+d9p/8QAVMKvmEYdS7jyZ0lcpiXqgmTXYbS7dqMBb3U40MEF0udMGR+kw3W0JBc7Dc4rcsw4oAx7Zg==", "base64"),
  type: "spki", format: "der",
});

export function verifyOffline(device, code, key = issuer) {
  if (!/^[A-Za-z0-9_-]{16}$/.test(device) || !/^[A-Za-z0-9_-]{29,180}$/.test(code)) return 0;
  const data = Buffer.from(code, "base64url");
  if (data.length <= 21 || data[0] !== 1 || data.subarray(1, 13).toString("base64url") !== device) return 0;
  if (!verify("sha256", data.subarray(0, 21), key, data.subarray(21))) return 0;
  const expiry = data.readBigInt64BE(13);
  return expiry > 0n && expiry <= 253402300799000n ? Number(expiry) : 0;
}
