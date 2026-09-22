"use strict";

/* ============================================================
   Mario-Style Adventure - a small self-contained platformer
   Pure canvas + vanilla JS, no external assets required.
   ============================================================ */

const canvas = document.getElementById("game");
const ctx = canvas.getContext("2d");

const TILE = 30;
const VIEW_COLS = canvas.width / TILE;   // 32
const VIEW_ROWS = canvas.height / TILE;  // 18

const GRAVITY = 0.62;
const MAX_FALL_SPEED = 16;
const MOVE_ACCEL = 0.55;
const AIR_ACCEL = 0.35;
const MAX_SPEED = 4.6;
const FRICTION = 0.55;
const JUMP_VELOCITY = -12.6;
const STOMP_BOUNCE = -8.5;
const ENEMY_SPEED = 1.15;

const scoreEl = document.getElementById("score");
const coinsEl = document.getElementById("coins");
const livesEl = document.getElementById("lives");
const timeEl = document.getElementById("time");
const overlay = document.getElementById("overlay");
const overlayTitle = document.getElementById("overlay-title");
const overlaySub = document.getElementById("overlay-sub");
const restartBtn = document.getElementById("restart-btn");

/* ----------------------------------------------------------
   Level construction
   ---------------------------------------------------------- */
function buildLevel() {
  const width = 130;
  const height = VIEW_ROWS;
  const grid = Array.from({ length: height }, () => Array(width).fill(" "));

  const pits = [
    [22, 23],
    [46, 47, 48],
    [72, 73],
    [98, 99, 100],
  ];
  const isPit = (x) => pits.some((p) => x >= p[0] && x <= p[p.length - 1]);

  for (let x = 0; x < width; x++) {
    if (!isPit(x)) {
      grid[height - 2][x] = "#";
      grid[height - 1][x] = "#";
    }
  }

  // A small staircase (classic Mario style) around x=30-36
  for (let i = 0; i < 5; i++) {
    for (let y = 0; y <= i; y++) {
      grid[height - 3 - y][30 + i] = "#";
    }
  }
  for (let i = 0; i < 5; i++) {
    for (let y = 0; y <= (4 - i); y++) {
      grid[height - 3 - y][37 + i] = "#";
    }
  }

  // Floating platforms
  const platforms = [
    [10, 11, 12], // cols
    [17, 18],
    [53, 54, 55, 56],
    [60, 61],
    [77, 78, 79],
    [85, 86],
    [105, 106, 107],
    [112, 113],
  ];
  const platformRows = [11, 9, 12, 9, 11, 8, 12, 9];
  platforms.forEach((cols, i) => {
    const row = platformRows[i];
    cols.forEach((c) => (grid[row][c] = "="));
  });

  // A couple of solid brick pillars for variety
  [64, 90].forEach((x) => {
    grid[height - 3][x] = "#";
  });

  // Flag pole near the end
  const flagCol = width - 6;
  for (let y = 2; y <= height - 3; y++) {
    grid[y][flagCol] = "|";
  }
  grid[2][flagCol] = "F";

  return { grid, width, height, flagCol };
}

function buildCoins(level) {
  const coinSpots = [
    [10, 10], [11, 10], [12, 10],
    [18, 8], [17, 8],
    [33, height_(level) - 8], [34, height_(level) - 9], [35, height_(level) - 10],
    [54, 11], [55, 11], [56, 11],
    [61, 8], [60, 8],
    [78, 10], [79, 10], [77, 10],
    [86, 7], [85, 7],
    [106, 11], [107, 11], [105, 11],
    [113, 8], [112, 8],
    [3, 12], [4, 12], [5, 12],
  ];
  return coinSpots.map(([cx, cy]) => ({
    x: cx * TILE + TILE / 2,
    y: cy * TILE + TILE / 2,
    collected: false,
  }));
}
function height_(level) {
  return level.height;
}

function buildEnemies() {
  const starts = [16, 26, 43, 58, 69, 84, 96, 110, 118];
  return starts.map((sx) => ({
    x: sx * TILE,
    y: (VIEW_ROWS - 2) * TILE - 26,
    w: 26,
    h: 26,
    vx: -ENEMY_SPEED,
    alive: true,
    squash: 0,
  }));
}

/* ----------------------------------------------------------
   Game state
   ---------------------------------------------------------- */
let level, coins, enemies, camera, player, particles;
let score, coinCount, lives, timeLeft, lastSecondTick;
let state = "playing"; // playing | win | over
let checkpointX;
let invincibleTimer = 0;
let flagAnimTimer = 0;
let elapsed = 0;

function newPlayer(x, y) {
  return {
    x, y,
    w: 24, h: 32,
    vx: 0, vy: 0,
    facing: 1,
    onGround: false,
    walkAnim: 0,
  };
}

function resetGame() {
  level = buildLevel();
  coins = buildCoins(level);
  enemies = buildEnemies();
  score = 0;
  coinCount = 0;
  lives = 3;
  timeLeft = 300;
  lastSecondTick = 0;
  checkpointX = TILE * 2;
  player = newPlayer(TILE * 2, (VIEW_ROWS - 2) * TILE - 40);
  camera = { x: 0 };
  invincibleTimer = 90;
  flagAnimTimer = 0;
  state = "playing";
  overlay.classList.add("hidden");
  updateHud();
}

function respawnPlayer() {
  player = newPlayer(checkpointX, (VIEW_ROWS - 2) * TILE - 200);
  player.y = findSafeSpawnY(checkpointX);
  invincibleTimer = 90;
}

function findSafeSpawnY(px) {
  const col = Math.floor(px / TILE);
  for (let row = 0; row < level.height; row++) {
    if (isSolid(col, row)) {
      return row * TILE - 40;
    }
  }
  return 0;
}

/* ----------------------------------------------------------
   Input
   ---------------------------------------------------------- */
const keys = { left: false, right: false, jump: false };

window.addEventListener("keydown", (e) => {
  if (["ArrowLeft", "KeyA"].includes(e.code)) keys.left = true;
  if (["ArrowRight", "KeyD"].includes(e.code)) keys.right = true;
  if (["ArrowUp", "KeyW", "Space"].includes(e.code)) {
    keys.jump = true;
    e.preventDefault();
  }
});
window.addEventListener("keyup", (e) => {
  if (["ArrowLeft", "KeyA"].includes(e.code)) keys.left = false;
  if (["ArrowRight", "KeyD"].includes(e.code)) keys.right = false;
  if (["ArrowUp", "KeyW", "Space"].includes(e.code)) keys.jump = false;
});

function bindTouch(id, onDown, onUp) {
  const el = document.getElementById(id);
  const start = (e) => { e.preventDefault(); onDown(); };
  const end = (e) => { e.preventDefault(); onUp(); };
  el.addEventListener("touchstart", start, { passive: false });
  el.addEventListener("touchend", end, { passive: false });
  el.addEventListener("mousedown", start);
  el.addEventListener("mouseup", end);
  el.addEventListener("mouseleave", end);
}
bindTouch("btn-left", () => (keys.left = true), () => (keys.left = false));
bindTouch("btn-right", () => (keys.right = true), () => (keys.right = false));
bindTouch("btn-jump", () => (keys.jump = true), () => (keys.jump = false));

restartBtn.addEventListener("click", resetGame);

/* ----------------------------------------------------------
   Collision helpers
   ---------------------------------------------------------- */
function isSolid(col, row) {
  if (row < 0 || row >= level.height || col < 0 || col >= level.width) return false;
  const t = level.grid[row][col];
  return t === "#" || t === "=";
}

function moveEntity(ent) {
  // Horizontal
  ent.x += ent.vx;
  const dir = Math.sign(ent.vx);
  if (dir !== 0) {
    const col = dir > 0 ? Math.floor((ent.x + ent.w) / TILE) : Math.floor(ent.x / TILE);
    const rowTop = Math.floor(ent.y / TILE);
    const rowBot = Math.floor((ent.y + ent.h - 1) / TILE);
    for (let row = rowTop; row <= rowBot; row++) {
      if (isSolid(col, row)) {
        if (dir > 0) ent.x = col * TILE - ent.w;
        else ent.x = (col + 1) * TILE;
        ent.vx = 0;
        break;
      }
    }
  }

  // Vertical
  ent.vy = Math.min(ent.vy + GRAVITY, MAX_FALL_SPEED);
  ent.y += ent.vy;
  ent.onGround = false;
  const vdir = Math.sign(ent.vy);
  if (vdir !== 0) {
    const row = vdir > 0 ? Math.floor((ent.y + ent.h) / TILE) : Math.floor(ent.y / TILE);
    const colL = Math.floor(ent.x / TILE);
    const colR = Math.floor((ent.x + ent.w - 1) / TILE);
    for (let col = colL; col <= colR; col++) {
      if (isSolid(col, row)) {
        if (vdir > 0) {
          ent.y = row * TILE - ent.h;
          ent.onGround = true;
        } else {
          ent.y = (row + 1) * TILE;
        }
        ent.vy = 0;
        break;
      }
    }
  }
}

/* ----------------------------------------------------------
   Update
   ---------------------------------------------------------- */
function updatePlayer(dt) {
  const accel = player.onGround ? MOVE_ACCEL : AIR_ACCEL;
  if (keys.left && !keys.right) {
    player.vx -= accel;
    player.facing = -1;
  } else if (keys.right && !keys.left) {
    player.vx += accel;
    player.facing = 1;
  } else if (player.onGround) {
    if (player.vx > 0) player.vx = Math.max(0, player.vx - FRICTION);
    else if (player.vx < 0) player.vx = Math.min(0, player.vx + FRICTION);
  }
  player.vx = Math.max(-MAX_SPEED, Math.min(MAX_SPEED, player.vx));

  if (keys.jump && player.onGround) {
    player.vy = JUMP_VELOCITY;
    player.onGround = false;
  }

  const prevBottom = player.y + player.h;
  moveEntity(player);

  if (Math.abs(player.vx) > 0.3 && player.onGround) {
    player.walkAnim += dt * 0.02 * Math.abs(player.vx);
  }

  // Update checkpoint when safely grounded and moved forward
  if (player.onGround && player.x > checkpointX + TILE * 4) {
    checkpointX = Math.floor(player.x / TILE) * TILE;
  }

  // Fell into a pit
  if (player.y > level.height * TILE + 100) {
    loseLife();
    return;
  }

  // Coins
  for (const c of coins) {
    if (c.collected) continue;
    const dx = Math.abs(c.x - (player.x + player.w / 2));
    const dy = Math.abs(c.y - (player.y + player.h / 2));
    if (dx < 18 && dy < 18) {
      c.collected = true;
      coinCount++;
      score += 100;
      updateHud();
    }
  }

  // Enemies
  for (const en of enemies) {
    if (!en.alive) continue;
    const overlapX = player.x < en.x + en.w && player.x + player.w > en.x;
    const overlapY = player.y < en.y + en.h && player.y + player.h > en.y;
    if (overlapX && overlapY) {
      const stomp = player.vy > 0 && prevBottom <= en.y + 10;
      if (stomp) {
        en.alive = false;
        player.vy = STOMP_BOUNCE;
        score += 200;
        updateHud();
      } else if (invincibleTimer <= 0) {
        loseLife();
        return;
      }
    }
  }

  // Flag / goal
  const flagX = level.flagCol * TILE;
  if (player.x + player.w >= flagX && state === "playing") {
    winLevel();
  }

  // World bounds
  player.x = Math.max(0, player.x);
}

function updateEnemies() {
  for (const en of enemies) {
    if (!en.alive) continue;
    en.x += en.vx;
    en.y += GRAVITY;
    const dir = Math.sign(en.vx);
    const feetRow = Math.floor((en.y + en.h + 4) / TILE);
    const aheadCol = dir > 0 ? Math.floor((en.x + en.w) / TILE) : Math.floor(en.x / TILE);
    const wallRow = Math.floor((en.y + en.h / 2) / TILE);

    let shouldTurn = false;
    if (!isSolid(aheadCol, feetRow)) shouldTurn = true; // about to walk off a ledge
    if (isSolid(aheadCol, wallRow)) shouldTurn = true; // wall ahead

    // resolve vertical collision (simple ground snap)
    const groundRow = Math.floor((en.y + en.h) / TILE);
    const colL = Math.floor(en.x / TILE);
    const colR = Math.floor((en.x + en.w - 1) / TILE);
    for (let col = colL; col <= colR; col++) {
      if (isSolid(col, groundRow)) {
        en.y = groundRow * TILE - en.h;
        break;
      }
    }

    if (shouldTurn) en.vx *= -1;
  }
}

function loseLife() {
  lives--;
  updateHud();
  if (lives <= 0) {
    gameOver();
  } else {
    respawnPlayer();
  }
}

function winLevel() {
  state = "win";
  score += Math.floor(timeLeft) * 10;
  updateHud();
  overlayTitle.textContent = "STAGE CLEAR!";
  overlaySub.textContent = `SCORE: ${score}  /  COIN: ${coinCount}`;
  overlay.classList.remove("hidden");
}

function gameOver() {
  state = "over";
  overlayTitle.textContent = "GAME OVER";
  overlaySub.textContent = `SCORE: ${score}  /  COIN: ${coinCount}`;
  overlay.classList.remove("hidden");
}

function updateHud() {
  scoreEl.textContent = `SCORE: ${score}`;
  coinsEl.textContent = `COIN: ${coinCount}`;
  livesEl.textContent = `LIVES: ${Math.max(0, lives)}`;
  timeEl.textContent = `TIME: ${Math.max(0, Math.ceil(timeLeft))}`;
}

function updateCamera() {
  const levelWidthPx = level.width * TILE;
  camera.x = Math.max(0, Math.min(player.x - canvas.width / 2, levelWidthPx - canvas.width));
}

/* ----------------------------------------------------------
   Rendering
   ---------------------------------------------------------- */
function drawBackground(t) {
  const grad = ctx.createLinearGradient(0, 0, 0, canvas.height);
  grad.addColorStop(0, "#5c94fc");
  grad.addColorStop(1, "#a7d8ff");
  ctx.fillStyle = grad;
  ctx.fillRect(0, 0, canvas.width, canvas.height);

  // distant hills (parallax)
  ctx.fillStyle = "#3fae4a";
  const hillOffset = -(camera.x * 0.3) % 300;
  for (let i = -1; i < canvas.width / 300 + 2; i++) {
    const hx = hillOffset + i * 300;
    ctx.beginPath();
    ctx.arc(hx, canvas.height - 40, 90, Math.PI, 0);
    ctx.fill();
  }

  // clouds
  ctx.fillStyle = "rgba(255,255,255,0.9)";
  const cloudOffset = -(camera.x * 0.5) % 260;
  for (let i = -1; i < canvas.width / 260 + 2; i++) {
    const cx = cloudOffset + i * 260 + 40;
    const cy = 60 + (i % 2) * 30;
    drawCloud(cx, cy);
  }
}

function drawCloud(x, y) {
  ctx.beginPath();
  ctx.arc(x, y, 16, 0, Math.PI * 2);
  ctx.arc(x + 18, y - 8, 18, 0, Math.PI * 2);
  ctx.arc(x + 38, y, 16, 0, Math.PI * 2);
  ctx.fill();
}

function drawTiles() {
  const colStart = Math.floor(camera.x / TILE);
  const colEnd = Math.ceil((camera.x + canvas.width) / TILE);
  for (let row = 0; row < level.height; row++) {
    for (let col = colStart; col <= colEnd; col++) {
      const t = level.grid[row] && level.grid[row][col];
      if (!t || t === " ") continue;
      const sx = col * TILE - camera.x;
      const sy = row * TILE;
      if (t === "#") {
        ctx.fillStyle = "#c96a2e";
        ctx.fillRect(sx, sy, TILE, TILE);
        ctx.strokeStyle = "rgba(0,0,0,0.25)";
        ctx.lineWidth = 1;
        ctx.strokeRect(sx + 0.5, sy + 0.5, TILE - 1, TILE - 1);
        ctx.beginPath();
        ctx.moveTo(sx, sy + TILE / 2);
        ctx.lineTo(sx + TILE, sy + TILE / 2);
        ctx.stroke();
      } else if (t === "=") {
        ctx.fillStyle = "#8a5a2b";
        ctx.fillRect(sx, sy, TILE, TILE * 0.6);
        ctx.fillStyle = "#a97a3f";
        ctx.fillRect(sx, sy, TILE, 4);
      } else if (t === "|") {
        ctx.fillStyle = "#3f8f3f";
        ctx.fillRect(sx + TILE / 2 - 2, sy, 4, TILE);
      } else if (t === "F") {
        ctx.fillStyle = "#3f8f3f";
        ctx.fillRect(sx + TILE / 2 - 2, sy, 4, TILE);
        ctx.fillStyle = flagAnimTimer > 0 ? "#ffd23f" : "#ff3b3b";
        ctx.beginPath();
        ctx.moveTo(sx + TILE / 2 + 2, sy + 4);
        ctx.lineTo(sx + TILE / 2 + 26, sy + 12);
        ctx.lineTo(sx + TILE / 2 + 2, sy + 20);
        ctx.closePath();
        ctx.fill();
      }
    }
  }
}

function drawCoins(t) {
  for (const c of coins) {
    if (c.collected) continue;
    const sx = c.x - camera.x;
    const sy = c.y + Math.sin(t / 150) * 2;
    const squish = Math.abs(Math.sin(t / 220));
    ctx.save();
    ctx.translate(sx, sy);
    ctx.scale(Math.max(0.2, squish), 1);
    ctx.fillStyle = "#ffd23f";
    ctx.beginPath();
    ctx.arc(0, 0, 9, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = "#e0a800";
    ctx.beginPath();
    ctx.arc(0, 0, 9, 0, Math.PI * 2);
    ctx.lineWidth = 2;
    ctx.stroke();
    ctx.restore();
  }
}

function drawEnemies() {
  for (const en of enemies) {
    if (!en.alive) continue;
    const sx = en.x - camera.x;
    const sy = en.y;
    ctx.fillStyle = "#8b4a2b";
    ctx.beginPath();
    ctx.ellipse(sx + en.w / 2, sy + en.h / 2 + 2, en.w / 2, en.h / 2 - 2, 0, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = "#5c2f18";
    ctx.fillRect(sx + 3, sy + en.h - 6, 6, 6);
    ctx.fillRect(sx + en.w - 9, sy + en.h - 6, 6, 6);
    ctx.fillStyle = "#fff";
    ctx.beginPath();
    ctx.arc(sx + en.w / 2 - 5, sy + en.h / 2 - 2, 3, 0, Math.PI * 2);
    ctx.arc(sx + en.w / 2 + 5, sy + en.h / 2 - 2, 3, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = "#000";
    ctx.beginPath();
    ctx.arc(sx + en.w / 2 - 5, sy + en.h / 2 - 2, 1.4, 0, Math.PI * 2);
    ctx.arc(sx + en.w / 2 + 5, sy + en.h / 2 - 2, 1.4, 0, Math.PI * 2);
    ctx.fill();
  }
}

function drawPlayer() {
  const sx = player.x - camera.x;
  const sy = player.y;
  const flip = player.facing < 0;
  const walking = Math.abs(player.vx) > 0.3 && player.onGround;
  const legOffset = walking ? Math.sin(player.walkAnim) * 4 : 0;

  if (invincibleTimer > 0 && Math.floor(invincibleTimer / 4) % 2 === 0) {
    ctx.globalAlpha = 0.4;
  }

  ctx.save();
  ctx.translate(sx + player.w / 2, 0);
  ctx.scale(flip ? -1 : 1, 1);
  ctx.translate(-player.w / 2, 0);

  // legs
  ctx.fillStyle = "#2255cc";
  ctx.fillRect(4, player.h - 10, 7, 10 + (player.onGround ? -legOffset : 0));
  ctx.fillRect(player.w - 11, player.h - 10, 7, 10 + (player.onGround ? legOffset : 0));

  // overalls body
  ctx.fillStyle = "#2255cc";
  ctx.fillRect(2, player.h - 22, player.w - 4, 14);

  // shirt/arms
  ctx.fillStyle = "#c1121f";
  ctx.fillRect(0, player.h - 22, player.w, 8);

  // face
  ctx.fillStyle = "#f4c092";
  ctx.fillRect(6, player.h - 30, player.w - 10, 10);

  // cap
  ctx.fillStyle = "#c1121f";
  ctx.fillRect(4, player.h - 32, player.w - 6, 6);
  ctx.fillRect(player.w - 12, player.h - 30, 10, 4);

  // eyes
  ctx.fillStyle = "#000";
  ctx.fillRect(player.w - 12, player.h - 26, 2, 3);

  ctx.restore();
  ctx.globalAlpha = 1;
}

function render(t) {
  drawBackground(t);
  drawTiles();
  drawCoins(t);
  drawEnemies();
  drawPlayer();
}

/* ----------------------------------------------------------
   Main loop
   ---------------------------------------------------------- */
let lastTime = 0;
function loop(timestamp) {
  const dt = Math.min(32, timestamp - lastTime || 16);
  lastTime = timestamp;
  elapsed += dt;

  if (invincibleTimer > 0) invincibleTimer -= 1;

  if (state === "playing") {
    updatePlayer(dt);
    if (state === "playing") {
      updateEnemies();
      updateCamera();

      lastSecondTick += dt;
      if (lastSecondTick >= 1000) {
        lastSecondTick -= 1000;
        timeLeft -= 1;
        updateHud();
        if (timeLeft <= 0) loseLife();
      }
    }
  }

  render(elapsed);
  requestAnimationFrame(loop);
}

resetGame();
requestAnimationFrame(loop);
