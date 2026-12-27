// Jogos já instalados pela Steam e pela Epic, lidos dos arquivos que elas deixam no computador.
const fs = require('fs'), path = require('path'), os = require('os');
const { execFile } = require('child_process');
const exists = p => { try { return fs.existsSync(p); } catch { return false; } };
const reg = () => new Promise(ok => execFile('reg', ['query', 'HKCU\\Software\\Valve\\Steam', '/v', 'SteamPath'], { windowsHide: true, timeout: 4000 }, (e, out) => ok(((/SteamPath\s+REG_SZ\s+(.+)/.exec(out || '') || [])[1] || '').trim())));

const val = (t, k) => (new RegExp(`"${k}"\\s+"((?:[^"\\\\]|\\\\.)*)"`, 'i').exec(t) || [])[1];
const TOOLS = /^(Steamworks Common|Proton|Steam Linux Runtime|SteamVR)/i;

async function steamGames() {
  const roots = process.platform === 'win32' ? [await reg(), 'C:\\Program Files (x86)\\Steam'] : [path.join(os.homedir(), '.steam/steam'), path.join(os.homedir(), '.local/share/Steam'), path.join(os.homedir(), '.var/app/com.valvesoftware.Steam/data/Steam')];
  const root = roots.find(r => r && exists(path.join(r, 'steamapps')));
  return root ? readSteam(root) : [];
}
function readSteam(root) {
  const libs = new Set([root]);
  try { for (const m of fs.readFileSync(path.join(root, 'steamapps/libraryfolders.vdf'), 'utf8').matchAll(/"path"\s+"([^"]+)"/g)) libs.add(m[1].replace(/\\\\/g, '\\')); } catch {}
  const out = [], seen = new Set();
  for (const l of libs) {
    let files; try { files = fs.readdirSync(path.join(l, 'steamapps')); } catch { continue; }
    for (const f of files) {
      if (!/^appmanifest_\d+\.acf$/.test(f)) continue;
      let t; try { t = fs.readFileSync(path.join(l, 'steamapps', f), 'utf8'); } catch { continue; }
      const appid = val(t, 'appid'), name = val(t, 'name');
      if (!appid || !name || TOOLS.test(name) || seen.has(appid)) continue;
      seen.add(appid);
      const c = path.join(root, 'appcache/librarycache');
      const art = [path.join(c, `${appid}_library_600x900.jpg`), path.join(c, appid, 'library_600x900.jpg')].find(exists);
      out.push({ id: 'steam:' + appid, platform: 'steam', appid, name, art: art || `https://cdn.cloudflare.steamstatic.com/steam/apps/${appid}/library_600x900.jpg`, artAlt: `https://cdn.cloudflare.steamstatic.com/steam/apps/${appid}/header.jpg` });
    }
  }
  return out;
}
function epicGames(dir = path.join(process.env.ProgramData || 'C:\\ProgramData', 'Epic\\EpicGamesLauncher\\Data\\Manifests')) {
  let files; try { files = fs.readdirSync(dir); } catch { return []; }
  const out = [];
  for (const f of files) {
    if (!f.endsWith('.item')) continue;
    try { const j = JSON.parse(fs.readFileSync(path.join(dir, f), 'utf8')); if (j.AppName && j.DisplayName && (j.AppCategories || []).includes('games') && (!j.MainGameAppName || j.MainGameAppName === j.AppName)) out.push({ id: 'epic:' + j.AppName, platform: 'epic', appName: j.AppName, name: j.DisplayName }); } catch {}
  }
  return out;
}
module.exports = { steamGames, readSteam, epicGames };
