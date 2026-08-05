import { readFileSync, readdirSync, statSync } from "node:fs";
import { extname, join, relative, resolve } from "node:path";

const root = resolve(process.cwd(), "dist");
const limits = {
  ".js": 420 * 1024,
  ".css": 120 * 1024,
  total: 900 * 1024,
};
const forbidden = [
  /https?:\/\/(?:localhost|127\.0\.0\.1)(?::\d+)?/i,
  /VITE_BACKEND_TARGET/,
  /DB_(?:URL|USERNAME|PASSWORD)/,
  /APISTATION_PROVIDER_SECRET_/,
  /Example-Only-(?:Password|Admin-Password)/,
  /fixture-once-value/,
  /@vite\/client/,
];

function files(directory) {
  return readdirSync(directory).flatMap((name) => {
    const path = join(directory, name);
    return statSync(path).isDirectory() ? files(path) : [path];
  });
}

const artifacts = files(root);
const sourceMaps = artifacts.filter((path) => path.endsWith(".map"));
if (sourceMaps.length) {
  throw new Error("生产构建不得包含 sourcemap。");
}

let total = 0;
for (const path of artifacts) {
  const bytes = statSync(path).size;
  const extension = extname(path).toLowerCase();
  total += bytes;
  if (extension in limits && bytes > limits[extension]) {
    throw new Error(`${relative(root, path)} 超过发布体积预算。`);
  }
  if ([".html", ".js", ".css", ".json"].includes(extension)) {
    const text = readFileSync(path, "utf8");
    if (forbidden.some((pattern) => pattern.test(text))) {
      throw new Error(`${relative(root, path)} 命中开发地址或敏感配置门禁。`);
    }
  }
}
if (total > limits.total) {
  throw new Error("生产构建总体积超过发布预算。");
}

const index = readFileSync(join(root, "index.html"), "utf8");
if (!index.includes('lang="zh-CN"') || !index.includes('name="viewport"')) {
  throw new Error("生产入口缺少语言或响应式视口声明。");
}

console.log(`release-check passed: ${artifacts.length} files, ${total} bytes`);
