// Lists the real footage dropped into media/ (see README) for the trailer page, which can't list folders itself.
const fs = require('fs'), path = require('path');
module.exports = () => {
  const ls = (d, re) => { try { return fs.readdirSync(path.join(__dirname, 'media', d)).filter(f => re.test(f)).sort(); } catch { return []; } };
  let game = {}; try { game = JSON.parse(fs.readFileSync(path.join(__dirname, 'media', 'game.json'), 'utf8')); } catch {}
  return { game, gameplay: ls('gameplay', /\.(mp4|webm|mov)$/i), covers: ls('covers', /\.(jpe?g|png|webp)$/i) };
};
