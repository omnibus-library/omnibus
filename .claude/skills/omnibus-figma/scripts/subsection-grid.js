// Pass as figma_execute `code`. Wraps each frame and its notes in a sub-section named for its state,
// lays the sub-sections out in ROWS inside PARENT, then resizes PARENT to fit. Moves nodes; deletes nothing.
const PARENT = '2:2139'; // the platform section, e.g. `Desktop · 1440`
const ROWS = [
  // One row per screen or flow, in reading order: [{ name: 'State · what's different', frame: '<id>', notes: ['<id>', …] }, …]
];
const PAD = 80, GAP = 120, NOTE_GAP = 24, NOTE_TO_FRAME = 32;
const FILL = [{ type: 'SOLID', color: { r: 0.075, g: 0.064, b: 0.052 } }];

const node = async id => {
  const n = await figma.getNodeByIdAsync(id);
  if (!n) throw new Error(`missing ${id}`);
  return n;
};
const wrap = async (parent, item) => {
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
  return sub;
};

if (!ROWS.flat().length) throw new Error('fill ROWS first: an empty grid would shrink PARENT to nothing');
const parent = await node(PARENT);
let y = 160, width = 0;
for (const row of ROWS) {
  let x = GAP, rowH = 0;
  for (const item of row) {
    const sub = await wrap(parent, item);
    sub.x = x;
    sub.y = y;
    x += sub.width + GAP;
    rowH = Math.max(rowH, sub.height);
  }
  width = Math.max(width, x);
  y += rowH + GAP;
}
parent.resizeWithoutConstraints(width, y);
return {
  section: parent.name,
  size: [parent.width, parent.height],
  loose: parent.children.filter(c => c.type !== 'SECTION').map(c => `${c.id} ${c.name}`),
};
