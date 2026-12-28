// Index.html + Code.gs 를 합쳐 앱 화면(assets/index.html)을 만든다. 실행: node make-assets.js
const fs = require('fs'), D = __dirname + '/';
const VERSION = 28; // 올릴 때마다 1씩 늘린다. 앱은 더 큰 번호만 받는다.
const hls = fs.readFileSync(D + '../lib/hls.light.min.js', 'utf8').replace(/\n?\/\/# sourceMappingURL.*/, ''); // hls.js 1.5.20, Apache-2.0
const shim = `<title>포토플릭스</title><meta name="viewport" content="width=device-width, initial-scale=1">
<script>
window.PF_VERSION = ${VERSION};
const store_ = (() => {
  let d = JSON.parse(localStorage.getItem('pf_videos') || 'null');
  const save = () => localStorage.setItem('pf_videos', JSON.stringify(d));
  if (!d) { d = {}; JSON.parse(PhotoflixNative.seed()).forEach(v => d['v_' + v.id] = JSON.stringify(v)); save(); }
  return { getProperties: () => ({ ...d }), getProperty: k => d[k] || null, setProperty: (k, v) => { d[k] = v; save(); },
    setProperties: o => { Object.assign(d, o); save(); }, deleteProperty: k => { delete d[k]; save(); } };
})();
const PropertiesService = { getScriptProperties: () => store_ };
const Utilities = { getUuid: () => Date.now().toString(36) + Math.random().toString(36).slice(2) };
const UrlFetchApp = { fetch: link => {
  const r = PhotoflixNative.fetch(link), i = r.indexOf('\\n'), code = Number(r.slice(0, i));
  if (!code) throw new Error('인터넷 연결을 확인해 주세요.');
  return { getResponseCode: () => code, getContentText: () => r.slice(i + 1) };
} };
</script>
<script>
${fs.readFileSync(D + '../Code.gs', 'utf8')}
const api_ = { listVideos, peekVideos, addVideos, deleteVideo, editVideo, editSeries, orderEpisodes, addToSeries, setPlaces, removeFromSeries, setPlot, refreshVideo };
window.google = { script: { run: { withSuccessHandler: ok => ({ withFailureHandler: no => new Proxy({}, { get: (_, f) => (...a) =>
  setTimeout(() => { let r; try { r = api_[f](...a); } catch (e) { return no(e); } ok(r); }, 50) }) }) } } };
</script>
<script>/* hls.js 1.5.20 (Apache-2.0) github.com/video-dev/hls.js */
${hls}
</script>
</head>`;
const tail = `<script>
function goBack() {
  const open = [...document.querySelectorAll('dialog[open]')].pop();
  if (open) { open.close(); return true; }
  if (!$('who').hidden) return false;
  const on = !$('player').hidden;
  if (!$('tv').hidden) { $('tvShut').click(); return true; }
  if (on && !$('sub').hidden) { $('sub').hidden = true; return true; }
  if (on) { close(); return true; }
  if (shown !== null) { hideSeries(); return true; }
  if (tab !== 'home' || filter) { go('home'); return true; }
  return false;
}
function updateReady() { $('update').hidden = $('apply').hidden = false; $('updateText').textContent = '새 버전이 준비됐어요.'; $('apply').textContent = '지금 적용'; $('apply').onclick = () => PhotoflixNative.apply(); }
function fromShare(text) { addShared(text); }
</script>
</body>`;
const h = fs.readFileSync(D + '../Index.html', 'utf8').replace('</head>', () => shim).replace('</body>', () => tail).trimEnd() + `\n<!--photoflix:${VERSION}-->\n`;
fs.mkdirSync(D + 'assets', { recursive: true });
fs.writeFileSync(D + 'assets/index.html', h);
fs.writeFileSync(D + '../app.html', h); // 자동 업데이트용으로 GitHub에 올리는 파일
