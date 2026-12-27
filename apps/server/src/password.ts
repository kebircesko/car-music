import { hashPassword } from "./auth.js";
process.stdout.write("New admin password (hidden): ");
if (!process.stdin.isTTY) throw new Error("Run in an interactive terminal");
process.stdin.setRawMode(true);
process.stdin.resume();
let password = "";
process.stdin.on("data", (buffer: Buffer) => {
  for (const char of buffer.toString()) {
    if (char === "\u0003") process.exit(1);
    if (char === "\r" || char === "\n") {
      process.stdin.setRawMode(false);
      if (password.length < 12) {
        console.error("\nUse at least 12 characters");
        process.exit(1);
      }
      console.log(`\nADMIN_PASSWORD_HASH=${hashPassword(password)}`);
      process.exit(0);
    }
    if (char === "\u007f") password = password.slice(0, -1);
    else password += char;
  }
});
