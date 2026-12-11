// Pass as figma_execute `code`. Wraps each frame and its notes in a sub-section named for its state,
// grids the sub-sections inside PARENT, then resizes PARENT to fit. Moves nodes; deletes nothing.
const PARENT = '2:2139'; // the platform section, e.g. `Desktop · 1440`
const COLS = 4; // 4 on desktop, 3 elsewhere
const ITEMS = [
  // In reading order: { name: 'State · what's different', frame: '<id>', notes: ['<id>', …] }
];
const PAD = 80, GAP = 120, NOTE_GAP = 24, NOTE_TO_FRAME = 32;
const FILL = [{ type: 'SOLID', color: { r: 0.075, g: 0.064, b: 0.052 } }];

const node = async id => {
  const n = await figma.getNodeByIdAsync(id);
  if (!n) throw new Error(`missing ${id}`);
  return n;
};
if (!ITEMS.length) throw new Error('fill ITEMS first: an empty grid would shrink PARENT to nothing');
const parent = await node(PARENT);
const subs = [];
for (const item of ITEMS) {
  const frame = await node(item.frame);
  const sub = figma.createSection();
  parent.appendChild(sub);
  sub.name = item.name;
  sub.fills = FILL;
  let x = PAD, noteH = 0;
  for (const id of item.notes ?? []) {
    const note = await node(id);
    sub.appendChild(note);
    note.x = x;
    note.y = PAD;
    x += note.width + NOTE_GAP;
    noteH = Math.max(noteH, note.height);
  }
  const frameY = noteH ? PAD + noteH + NOTE_TO_FRAME : PAD;
  sub.appendChild(frame);
  frame.x = PAD;
  frame.y = frameY;
  sub.resizeWithoutConstraints(Math.max(frame.width, x - NOTE_GAP - PAD) + 2 * PAD, frameY + frame.height + PAD);
  subs.push(sub);
}
const colW = [], rowH = [];
subs.forEach((s, i) => {
  const c = i % COLS, r = Math.floor(i / COLS);
  colW[c] = Math.max(colW[c] ?? 0, s.width);
  rowH[r] = Math.max(rowH[r] ?? 0, s.height);
});
const offset = (sizes, n) => sizes.slice(0, n).reduce((a, b) => a + b + GAP, 0);
subs.forEach((s, i) => {
  s.x = GAP + offset(colW, i % COLS);
  s.y = 160 + offset(rowH, Math.floor(i / COLS));
});
parent.resizeWithoutConstraints(GAP + offset(colW, colW.length), 160 + offset(rowH, rowH.length));
return {
  section: parent.name,
  size: [parent.width, parent.height],
  loose: parent.children.filter(c => c.type !== 'SECTION').map(c => `${c.id} ${c.name}`),
};
