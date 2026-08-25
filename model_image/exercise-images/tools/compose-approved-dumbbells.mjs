import fs from "node:fs/promises";
import path from "node:path";
import { createRequire } from "node:module";

const require = createRequire(import.meta.url);
const [
  sharpModulePath,
  catalogPath,
  assetId,
  basePath,
  outputPath,
  leftXText,
  leftYText,
  rightXText,
  rightYText,
] = process.argv.slice(2);

if (
  !sharpModulePath
  || !catalogPath
  || !assetId
  || !basePath
  || !outputPath
  || [leftXText, leftYText, rightXText, rightYText].some((value) => value == null)
) {
  throw new Error(
    "Usage: node compose-approved-dumbbells.mjs <sharp-module> <catalog-json> <asset-id> <base-png> <output-png> <left-x> <left-y> <right-x> <right-y>",
  );
}

const sharp = require(sharpModulePath);
const targets = [
  [Number(leftXText), Number(leftYText)],
  [Number(rightXText), Number(rightYText)],
];
if (targets.flat().some((value) => !Number.isFinite(value))) {
  throw new Error(`Invalid hand targets: ${targets.flat().join(",")}`);
}

const catalog = JSON.parse(await fs.readFile(catalogPath, "utf8"));
const asset = catalog.assets.find((candidate) => candidate.id === assetId);
if (!asset) throw new Error(`Unknown equipment asset: ${assetId}`);

const equipmentPath = path.resolve(path.dirname(catalogPath), asset.file);
const equipment = await sharp(equipmentPath).ensureAlpha().raw().toBuffer({ resolveWithObject: true });
let left = equipment.info.width;
let top = equipment.info.height;
let right = -1;
let bottom = -1;
for (let y = 0; y < equipment.info.height; y += 1) {
  for (let x = 0; x < equipment.info.width; x += 1) {
    if (equipment.data[(y * equipment.info.width + x) * 4 + 3] === 0) continue;
    left = Math.min(left, x);
    top = Math.min(top, y);
    right = Math.max(right, x);
    bottom = Math.max(bottom, y);
  }
}
if (right < left || bottom < top) throw new Error(`Equipment asset has no visible pixels: ${equipmentPath}`);

const cropWidth = right - left + 1;
const cropHeight = bottom - top + 1;
const gripCenter = [
  asset.anchors.grip_center[0] * asset.canvas.width,
  asset.anchors.grip_center[1] * asset.canvas.height,
];
const scale = 0.22;
const resized = await sharp(equipmentPath)
  .extract({ left, top, width: cropWidth, height: cropHeight })
  .resize({
    width: Math.round(cropWidth * scale),
    height: Math.round(cropHeight * scale),
    fit: "fill",
  })
  .png()
  .toBuffer();

const gripOffset = {
  x: Math.round((gripCenter[0] - left) * scale),
  y: Math.round((gripCenter[1] - top) * scale),
};
const composite = targets.map(([targetX, targetY]) => ({
  input: resized,
  left: Math.round(targetX - gripOffset.x),
  top: Math.round(targetY - gripOffset.y),
}));

await fs.mkdir(path.dirname(outputPath), { recursive: true });
await sharp(basePath)
  .ensureAlpha()
  .composite(composite)
  .png({ compressionLevel: 9, adaptiveFiltering: true })
  .toFile(outputPath);

console.log(JSON.stringify({
  output: path.normalize(outputPath),
  equipment: assetId,
  equipmentPath: path.normalize(equipmentPath),
  alphaBounds: { left, top, right, bottom },
  gripCenter,
  scale,
  targets,
}));
