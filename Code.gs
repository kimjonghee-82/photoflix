/**
 * 포토플릭스 - 구글포토 공유 영상을 넷플릭스처럼 보는 웹앱
 * 비밀번호가 없으므로 앱 주소를 아는 사람은 누구나 영상을 추가/삭제할 수 있습니다.
 */
function doGet() {
  return HtmlService.createHtmlOutputFromFile('Index')
    .setTitle('포토플릭스')
    .addMetaTag('viewport', 'width=device-width, initial-scale=1');
}

/** 전체 영상 목록 (최근 추가순) */
function listVideos() {
  const all = PropertiesService.getScriptProperties().getProperties();
  return Object.keys(all)
    .filter(function (k) { return k.indexOf('v_') === 0; })
    .map(function (k) {
      const v = JSON.parse(all[k]);
      const m = v.series === undefined && v.title.match(/^(.+) \d+화$/); // 예전 버전의 앨범 영상
      if (m) { v.series = m[1]; v.title = ''; }
      return v;
    })
    .sort(function (a, b) { return b.added - a.added || a.order - b.order; });
}

/**
 * 공유링크 등록. series 를 주면 그 시리즈의 다음 화로 붙는다.
 * allow: 볼 수 있는 프로필 id 목록. ['*'] 는 모두, [] 는 주인(나)만.
 * 영상이 여러 개인 앨범 링크는 시리즈 이름이 없어도 시리즈로 만든다.
 */
function addVideos(link, title, category, series, allow) {
  link = checkLink_(link);
  title = clean_(title, 100);
  series = clean_(series, 60);
  category = clean_(category, 40);
  const all = listVideos();
  const existing = {};
  all.forEach(function (v) { existing[v.link + '|' + v.key] = true; });
  const fresh = readShare_(link).filter(function (f) { return !existing[link + '|' + f.key]; });
  if (!fresh.length) throw new Error('이미 등록된 영상입니다.');
  if (!series && fresh.length > 1) { series = title; title = ''; }
  if (!series && !title) throw new Error('제목이나 시리즈 이름을 넣어 주세요.');

  const eps = all.filter(function (v) { return series && v.series === series; });
  if (eps.length) category = eps[0].category;
  const last = eps.reduce(function (m, v) { return Math.max(m, v.order); }, -1);
  const added = Date.now();
  const props = {};
  fresh.forEach(function (f, i) {
    const id = Utilities.getUuid();
    props['v_' + id] = JSON.stringify({
      id: id, link: link, key: f.key, src: f.src, ms: f.ms,
      title: title && fresh.length > 1 ? title + ' ' + (i + 1) : title,
      series: series, category: category || '내 영상', added: added, order: last + 1 + i,
      allow: allow || []
    });
  });
  PropertiesService.getScriptProperties().setProperties(props);
  return fresh.length;
}

function deleteVideo(id) {
  PropertiesService.getScriptProperties().deleteProperty('v_' + id);
}

/** 제목·시리즈·분류 바꾸기. 다른 시리즈로 옮기면 그 시리즈의 마지막 화가 된다. */
function editVideo(id, title, category, series, allow) {
  const all = listVideos();
  const v = all.filter(function (x) { return x.id === id; })[0];
  if (!v) throw new Error('삭제된 영상입니다.');
  title = clean_(title, 100);
  series = clean_(series, 60);
  if (!series && !title) throw new Error('제목이나 시리즈 이름을 넣어 주세요.');
  v.category = clean_(category, 40) || '내 영상';
  if (series && series !== v.series) {
    const eps = all.filter(function (x) { return x.series === series; });
    v.order = eps.reduce(function (m, x) { return Math.max(m, x.order); }, -1) + 1;
    if (eps.length) v.category = eps[0].category;
  }
  v.title = title;
  v.allow = allow || [];
  v.series = series;
  save_([v]);
}

/** 시리즈 이름·분류 바꾸기 */
function editSeries(oldName, name, category, allow) {
  name = clean_(name, 60);
  if (!name) throw new Error('시리즈 이름을 넣어 주세요.');
  const all = listVideos();
  if (name !== oldName && all.some(function (v) { return v.series === name; })) {
    throw new Error('같은 이름의 시리즈가 이미 있습니다.');
  }
  save_(all.filter(function (v) { return v.series === oldName; }).map(function (v) {
    v.series = name;
    v.category = clean_(category, 40) || '내 영상';
    if (allow) v.allow = allow;
    return v;
  }));
}

/** 회차 순서를 ids 순서대로 다시 매긴다. */
function orderEpisodes(ids) {
  save_(listVideos().filter(function (v) { return ids.indexOf(v.id) >= 0; })
    .map(function (v) { v.order = ids.indexOf(v.id); return v; }));
}

function save_(list) {
  const props = {};
  list.forEach(function (v) { props['v_' + v.id] = JSON.stringify(v); });
  PropertiesService.getScriptProperties().setProperties(props);
}

function clean_(text, max) {
  return String(text || '').trim().slice(0, max);
}

/** 저장해 둔 영상 주소가 만료됐을 때 공유링크에서 새 주소를 얻는다. */
function refreshVideo(id) {
  const store = PropertiesService.getScriptProperties();
  const raw = store.getProperty('v_' + id);
  if (!raw) throw new Error('삭제된 영상입니다.');
  const v = JSON.parse(raw);
  const hit = readShare_(v.link).filter(function (f) { return f.key === v.key; })[0];
  if (!hit) throw new Error('공유가 해제되었거나 앨범에서 삭제된 영상입니다.');
  v.src = hit.src;
  store.setProperty('v_' + id, JSON.stringify(v));
  return v;
}

function checkLink_(link) {
  const m = String(link || '').match(
    /https:\/\/(?:photos\.app\.goo\.gl\/[\w-]+|photos\.google\.com\/(?:u\/\d+\/)?share\/[\w-]+(?:\/photo\/[\w-]+)?(?:\?key=[\w-]+)?)/);
  if (!m) throw new Error('구글포토 공유링크가 아닙니다. (https://photos.app.goo.gl/... 형식)');
  return m[0];
}

function readShare_(link) {
  const res = UrlFetchApp.fetch(link, { muteHttpExceptions: true, followRedirects: true });
  if (res.getResponseCode() !== 200) {
    throw new Error('공유링크를 열 수 없습니다. 링크 공유가 켜져 있는지 확인하세요. (' + res.getResponseCode() + ')');
  }
  const list = parseShare_(res.getContentText());
  if (!list.length) throw new Error('이 링크에서 영상을 찾지 못했습니다.');
  return list;
}

/**
 * 공유 페이지 안의 항목: ["AF1Qip...",["https://lh3.googleusercontent.com/pw/...",가로,세로 ... "76647426":[재생시간ms
 * 공식 API가 아니므로 구글이 페이지 구조를 바꾸면 이 함수를 고쳐야 한다.
 */
function parseShare_(html) {
  const re = /(?:"(AF1Qip[\w-]+)",\s*\[\s*)?"(https:\/\/lh3\.googleusercontent\.com\/pw\/[\w-]+)/g;
  const hits = [];
  let m;
  while ((m = re.exec(html))) hits.push({ key: m[1] || '', src: m[2], at: m.index });
  const bySrc = {};
  hits.forEach(function (h, i) {
    const chunk = html.slice(h.at, i + 1 < hits.length ? hits[i + 1].at : html.length);
    const d = chunk.match(/"76647426":\[(\d+)/);
    const o = bySrc[h.src] || (bySrc[h.src] = { key: '', src: h.src, ms: 0, video: false });
    if (h.key) o.key = h.key;
    if (d) { o.video = true; o.ms = Number(d[1]); }
  });
  const all = Object.keys(bySrc).map(function (k) { return bySrc[k]; });
  const videos = all.filter(function (o) { return o.video; });
  // 영상 표시가 없어도 항목이 하나뿐이면 재생을 시도해 본다.
  return videos.length ? videos : (all.length === 1 ? all : []);
}
