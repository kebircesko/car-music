import {
  scryptSync,
  randomBytes,
  timingSafeEqual,
  createHash,
} from "node:crypto";
import jwt from "jsonwebtoken";
export function hashPassword(password: string) {
  const salt = randomBytes(16).toString("hex");
  return `${salt}:${scryptSync(password, salt, 64).toString("hex")}`;
}
export function verifyPassword(password: string, hash: string) {
  const [salt, key] = hash.split(":");
  if (!salt || !key || !/^[a-f0-9]{128}$/.test(key)) return false;
  return timingSafeEqual(
    Buffer.from(key, "hex"),
    scryptSync(password, salt, 64),
  );
}
export const tokenHash = (token: string) =>
  createHash("sha256").update(token).digest("hex");
export function signTokens(
  user: string,
  secret: string,
  refreshSecret: string,
) {
  return {
    accessToken: jwt.sign({ type: "access" }, secret, {
      subject: user,
      issuer: "car-music",
      audience: "car-music",
      expiresIn: "15m",
      jwtid: randomBytes(16).toString("hex"),
    }),
    refreshToken: jwt.sign({ type: "refresh" }, refreshSecret, {
      subject: user,
      issuer: "car-music",
      audience: "car-music",
      expiresIn: "30d",
      jwtid: randomBytes(32).toString("hex"),
    }),
  };
}
export function verifyToken(
  token: string,
  secret: string,
  type: string,
  user: string,
) {
  const claims = jwt.verify(token, secret, {
    algorithms: ["HS256"],
    issuer: "car-music",
    audience: "car-music",
    subject: user,
  });
  if (typeof claims === "string" || claims.type !== type)
    throw new Error("Invalid token");
  return claims;
}
