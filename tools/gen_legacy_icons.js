#!/usr/bin/env node
/*
 * 生成传统桌面图标 PNG（mipmap-*dpi/ic_launcher.png 与 ic_launcher_round.png）：
 * 白色底 + 居中的图形标（高约 54%），与自适应图标（mipmap-anydpi-v26，前景矢量 + 白底）一致。
 *
 * 只在更换设计稿后手动重生一次；CI 不依赖 Node / sharp（PNG 已入库）。
 *   cd /tmp/hg_tools && npm i sharp
 *   NODE_PATH=/tmp/hg_tools/node_modules node tools/gen_legacy_icons.js
 */
const fs = require('fs');
const path = require('path');
const sharp = require('sharp');

const ROOT = path.resolve(__dirname, '..');
const SVG = fs.readFileSync(path.join(ROOT, 'brand', 'hypergesture_graphic.svg'));
const RES = path.join(ROOT, 'apk', 'src', 'res');
const DENSITIES = { mdpi: 48, hdpi: 72, xhdpi: 96, xxhdpi: 144, xxxhdpi: 192 };

// 图形标原始比例 175:196
const RATIO = 175 / 196;

async function main() {
  // 先渲染一张 2048 高的透明底母图，再按尺寸缩小，边缘更干净
  const master = await sharp(SVG, { density: 1200 }).resize({ height: 2048 }).png().toBuffer();

  for (const [density, size] of Object.entries(DENSITIES)) {
    const dir = path.join(RES, `mipmap-${density}`);
    fs.mkdirSync(dir, { recursive: true });

    // 方图标：白色圆角方（圆角 23%）+ 图形标高 54%
    const squareMask = Buffer.from(
      `<svg xmlns="http://www.w3.org/2000/svg" width="${size}" height="${size}" viewBox="0 0 ${size} ${size}">` +
      `<rect width="${size}" height="${size}" rx="${(size * 0.23).toFixed(2)}" fill="#FFFFFF"/></svg>`);
    const gh = Math.round(size * 0.54);
    const gw = Math.round(gh * RATIO);
    const icon = await sharp(master).resize({ height: gh, width: gw }).png().toBuffer();
    await sharp(squareMask)
      .composite([{ input: icon, left: Math.round((size - gw) / 2), top: Math.round((size - gh) / 2) }])
      .png().toFile(path.join(dir, 'ic_launcher.png'));

    // 圆形图标：白色圆 + 图形标高 50%
    const roundMask = Buffer.from(
      `<svg xmlns="http://www.w3.org/2000/svg" width="${size}" height="${size}" viewBox="0 0 ${size} ${size}">` +
      `<circle cx="${size / 2}" cy="${size / 2}" r="${size / 2}" fill="#FFFFFF"/></svg>`);
    const rh = Math.round(size * 0.50);
    const rw = Math.round(rh * RATIO);
    const ricon = await sharp(master).resize({ height: rh, width: rw }).png().toBuffer();
    await sharp(roundMask)
      .composite([{ input: ricon, left: Math.round((size - rw) / 2), top: Math.round((size - rh) / 2) }])
      .png().toFile(path.join(dir, 'ic_launcher_round.png'));
    console.log(`mipmap-${density}: ${size}px`);
  }
}

main().catch((e) => { console.error(e); process.exit(1); });
