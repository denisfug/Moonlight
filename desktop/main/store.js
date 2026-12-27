// Dados do app em JSON. Grava num arquivo temporário e troca, para uma queda de luz não apagar nada.
const fs = require('fs'), path = require('path');

class Store {
  constructor(dir) { this.dir = dir; this.data = {}; this.timers = {}; fs.mkdirSync(dir, { recursive: true }); }
  file(name) { return path.join(this.dir, name + '.json'); }
  get(name, fallback) {
    if (!(name in this.data)) {
      try { this.data[name] = JSON.parse(fs.readFileSync(this.file(name), 'utf8')); }
      catch (e) {
        if (e.code !== 'ENOENT') { try { fs.copyFileSync(this.file(name), this.file(name) + '.estragado'); } catch {} }
        this.data[name] = fallback;
      }
    }
    return this.data[name];
  }
  set(name, value) { this.data[name] = value; clearTimeout(this.timers[name]); this.timers[name] = setTimeout(() => this.write(name), 250); return value; }
  write(name) {
    clearTimeout(this.timers[name]); delete this.timers[name];
    const f = this.file(name);
    fs.writeFileSync(f + '.tmp', JSON.stringify(this.data[name]));
    fs.renameSync(f + '.tmp', f);
  }
  flush() { for (const n of Object.keys(this.timers)) this.write(n); }
}
module.exports = { Store };
