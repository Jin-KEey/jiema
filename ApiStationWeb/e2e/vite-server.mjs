import { createServer } from "vite";

process.env.VITE_BACKEND_TARGET = "http://127.0.0.1:8089";
process.env.VITE_LUBAN_RECONCILIATION_ENABLED = "false";

const server = await createServer({
  server: {
    host: "127.0.0.1",
    port: 4173,
    strictPort: true,
  },
});

await server.listen();

async function close() {
  await server.close();
  process.exit(0);
}

process.once("SIGINT", close);
process.once("SIGTERM", close);
