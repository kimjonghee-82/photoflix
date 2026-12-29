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
/** 링크에 든 영상을 미리 본다. same: 이미 있는 바로 그 영상, near: 길이가 천분의 1초까지 같은 영상 */
const recent_ = {};
function peekVideos(link) {
  link = checkLink_(link);
  const all = listVideos();
  const found = readShare_(link);
  recent_[link] = { at: Date.now(), found: found };
  return found.map(function (f) {
    const same = all.filter(function (v) { return v.link === link && v.key === f.key || f.key && v.key === f.key; })[0];
    const near = !same && f.ms ? all.filter(function (v) { return v.ms === f.ms; })[0] : null;
    return { link: link, key: f.key, src: f.src, ms: f.ms, same: same ? same.id : '', near: near ? near.id : '' };
  });
}

/** names: { 영상 열쇠: 제목 }. 있으면 거기 든 영상만 넣고, 제목을 비워 두었을 때 그 제목을 쓴다. */
function addVideos(link, title, category, series, allow, names) {
  link = checkLink_(link);
  title = clean_(title, 100);
  series = clean_(series, 60);
  category = clean_(category, 40);
  const all = listVideos();
  const existing = {};
  all.forEach(function (v) { existing[v.link + '|' + v.key] = v; if (v.key) existing[v.key] = v; });
  const saved = recent_[link] && Date.now() - recent_[link].at < 6e5 ? recent_[link].found : readShare_(link);
  const found = names ? Object.keys(names).map(function (k) { return saved.filter(function (f) { return f.key === k; })[0]; }).filter(Boolean) : saved; // names 에 적힌 순서대로
  const fresh = found.filter(function (f) { return !existing[link + '|' + f.key] && !(f.key && existing[f.key]); });
  const again = series ? found.filter(function (f) { return fresh.indexOf(f) < 0; }).map(function (f) {
    return existing[link + '|' + f.key] || existing[f.key];
  }).filter(function (v) { return !placeIn_(v, series); }) : [];
  if (!fresh.length && !again.length) throw new Error('이미 등록된 영상입니다.');
  if (!series && !title && fresh.length === 1 && names) title = clean_(names[fresh[0].key], 100);
  if (!series && !title && fresh.length === 1) throw new Error('제목이나 시리즈 이름을 넣어 주세요.');

  if (again.length) addToSeries(again.map(function (v) { return v.id; }), series, category);
  if (!fresh.length) return again.length;
  const end = seriesEnd_(listVideos(), series);
  const added = Date.now();
  const props = {};
  fresh.forEach(function (f, i) {
    const id = Utilities.getUuid();
    props['v_' + id] = JSON.stringify({
      id: id, link: link, key: f.key, src: f.src, ms: f.ms,
      // 시리즈 이름이 없으면 영상마다 따로 등록하므로 제목이 꼭 있어야 한다
      title: fresh.length === 1 && title || clean_(names && names[f.key], 100) || (title || !series ? (title || '영상') + ' ' + (i + 1) : ''),
      series: series, category: end.category || category || '내 영상', added: added, order: end.next + i,
      allow: allow || []
    });
  });
  PropertiesService.getScriptProperties().setProperties(props);
  return fresh.length + again.length;
}

/*
 * 한 영상은 여러 시리즈에 들어갈 수 있다. 첫 자리는 v.series/order/category 에,
 * 나머지는 v.also = [{ s: 시리즈, o: 순서, c: 분류, a: 넣은 때 }] 에 둔다. s 가 '' 이면 단독 영상.
 */
function places_(v) {
  return [{ s: v.series || '', o: v.order, c: v.category }].concat(v.also || []);
}

function put_(v, places) {
  v.series = places[0].s;
  v.order = places[0].o;
  v.category = places[0].c;
  if (places.length > 1) v.also = places.slice(1); else delete v.also;
  return v;
}

function placeIn_(v, series) {
  return places_(v).filter(function (p) { return p.s === series; })[0];
}

/** 시리즈의 다음 순서와 분류 */
function seriesEnd_(all, series) {
  const end = { next: 0, category: '' };
  if (series) all.forEach(function (v) {
    const p = placeIn_(v, series);
    if (p) { end.next = Math.max(end.next, p.o + 1); end.category = p.c; }
  });
  return end;
}

function find_(all, id) {
  const v = all.filter(function (x) { return x.id === id; })[0];
  if (!v) throw new Error('삭제된 영상입니다.');
  return v;
}

/** 있는 영상들을 시리즈 끝에 넣는다. 원래 있던 곳에도 그대로 남는다. */
function addToSeries(ids, series, category) {
  series = clean_(series, 60);
  if (!series) throw new Error('시리즈 이름을 넣어 주세요.');
  const all = listVideos();
  const end = seriesEnd_(all, series);
  const now = Date.now();
  save_(ids.map(function (id) { return find_(all, id); })
    .filter(function (v) { return !placeIn_(v, series); })
    .map(function (v, i) {
      return put_(v, places_(v).concat({ s: series, o: end.next + i, c: end.category || clean_(category, 40) || v.category, a: now }));
    }));
}

/** 영상 하나가 들어갈 시리즈를 통째로 정한다. names 의 '' 는 단독 영상. title 은 단독으로 둘 때 쓸 제목. */
function setPlaces(id, names, title) {
  names = names.map(function (n) { return clean_(n, 60); }).filter(function (n, i, a) { return a.indexOf(n) === i; });
  if (!names.length) throw new Error('한 곳 이상 골라 주세요.');
  const all = listVideos();
  const v = find_(all, id);
  const old = places_(v);
  const keep = old.filter(function (p) { return names.indexOf(p.s) >= 0; });
  const now = Date.now();
  const more = names.filter(function (n) { return !placeIn_(v, n); }).map(function (n) {
    const end = seriesEnd_(all, n);
    return { s: n, o: end.next, c: end.category || old[0].c, a: now };
  });
  if (names.indexOf('') >= 0 && !v.title) v.title = clean_(title, 100) || '제목 없는 영상';
  save_([put_(v, keep.concat(more))]);
}

/** 이 시리즈에서만 뺀다. 다른 곳에 없으면 단독 영상으로 남긴다. */
function removeFromSeries(id, series, title) {
  const v = find_(listVideos(), id);
  const names = places_(v).map(function (p) { return p.s; }).filter(function (n) { return n !== series; });
  setPlaces(id, names.length ? names : [''], title);
}

/** 간단한 줄거리 */
function setPlot(id, plot) {
  const v = find_(listVideos(), id);
  plot = clean_(plot, 300);
  if (plot) v.plot = plot; else delete v.plot;
  save_([v]);
}

/** 앱에서 완전히 지운다 (모든 시리즈에서). */
function deleteVideo(id) {
  PropertiesService.getScriptProperties().deleteProperty('v_' + id);
}

/** 제목·분류·공개 범위 바꾸기. from 자리의 시리즈가 바뀌면 그 자리만 옮긴다. */
function editVideo(id, title, category, series, allow, from) {
  const all = listVideos();
  const v = find_(all, id);
  title = clean_(title, 100);
  series = clean_(series, 60);
  category = clean_(category, 40) || '내 영상';
  if (from === undefined) from = v.series || '';
  if (!series && !title) throw new Error('제목이나 시리즈 이름을 넣어 주세요.');
  let places = places_(v);
  const p = places.filter(function (x) { return x.s === from; })[0] || places[0]; // places 안의 것을 직접 고친다
  if (series !== p.s) {
    if (placeIn_(v, series)) places = places.filter(function (x) { return x !== p; });
    else {
      const end = seriesEnd_(all, series);
      p.s = series;
      p.o = end.next;
      p.c = end.category || category;
    }
  } else p.c = category;
  if (!title && places.some(function (x) { return !x.s; })) throw new Error('단독으로도 보이는 영상이라 제목이 필요합니다.');
  v.title = title;
  v.allow = allow || [];
  save_([put_(v, places)]);
}

/** 시리즈 이름·분류·공개 범위 바꾸기 */
function editSeries(oldName, name, category, allow) {
  name = clean_(name, 60);
  category = clean_(category, 40) || '내 영상';
  if (!name) throw new Error('시리즈 이름을 넣어 주세요.');
  const all = listVideos();
  if (name !== oldName && all.some(function (v) { return placeIn_(v, name); })) {
    throw new Error('같은 이름의 시리즈가 이미 있습니다.');
  }
  save_(all.filter(function (v) { return placeIn_(v, oldName); }).map(function (v) {
    const places = places_(v);
    places.forEach(function (p) { if (p.s === oldName) { p.s = name; p.c = category; } });
    if (allow) v.allow = allow;
    return put_(v, places);
  }));
}

/** 한 시리즈의 회차 순서를 ids 순서대로 다시 매긴다. */
function orderEpisodes(series, ids) {
  save_(listVideos().filter(function (v) { return ids.indexOf(v.id) >= 0 && placeIn_(v, series); }).map(function (v) {
    const places = places_(v);
    places.forEach(function (p) { if (p.s === series) p.o = ids.indexOf(v.id); });
    return put_(v, places);
  }));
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
