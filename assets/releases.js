/*
 * Populates the "Stable" and "Beta" cards on the CanReg5 GitHub Pages site
 * using the public GitHub Releases API. If the API is unreachable (offline,
 * rate-limited), the cards keep their static fallback links.
 */
(function () {
  'use strict';

  var REPO = 'IARC-CSU/CanReg5';
  var API = 'https://api.github.com/repos/' + REPO + '/releases?per_page=50';

  // Known release assets, in display order. Matched case-insensitively by exact file name.
  var ASSETS = [
    { name: 'CanReg5-Setup.zip', label: 'Windows installer' },
    { name: 'CanReg5-with-R-Setup.zip', label: 'Windows installer (with R)' },
    { name: 'CanReg5-Windows.zip', label: 'Windows (portable zip)' },
    { name: 'CanReg5-macOS.dmg', label: 'macOS installer (.dmg)' },
    { name: 'CanReg5-macOS.zip', label: 'macOS' },
    { name: 'CanReg5-Linux.zip', label: 'Linux' },
    { name: 'CanReg5-Instructions.pdf', label: 'Instructions (PDF)' }
  ];

  document.getElementById('year').textContent = new Date().getFullYear();

  function field(card, name) {
    return card.querySelector('[data-field="' + name + '"]');
  }

  function formatDate(iso) {
    try {
      return new Date(iso).toLocaleDateString(undefined, { year: 'numeric', month: 'long', day: 'numeric' });
    } catch (e) {
      return iso.substring(0, 10);
    }
  }

  function formatSize(bytes) {
    if (!bytes) { return ''; }
    var mb = bytes / (1024 * 1024);
    return mb >= 1 ? mb.toFixed(0) + ' MB' : Math.max(1, Math.round(bytes / 1024)) + ' kB';
  }

  function fill(card, release) {
    field(card, 'version').textContent = release.name || release.tag_name;
    field(card, 'date').textContent = 'Published ' + formatDate(release.published_at);
    field(card, 'page').href = release.html_url;

    var container = field(card, 'downloads');
    container.textContent = '';
    var byName = {};
    (release.assets || []).forEach(function (a) { byName[a.name.toLowerCase()] = a; });

    ASSETS.forEach(function (spec) {
      var asset = byName[spec.name.toLowerCase()];
      if (!asset) { return; }
      var a = document.createElement('a');
      a.className = 'download';
      a.href = asset.browser_download_url;
      a.textContent = spec.label;
      var size = document.createElement('span');
      size.className = 'size';
      size.textContent = formatSize(asset.size);
      a.appendChild(size);
      container.appendChild(a);
    });

    if (!container.children.length) {
      var p = document.createElement('p');
      p.className = 'muted';
      p.textContent = 'Downloads are being built – see the release page.';
      container.appendChild(p);
    }
  }

  function unavailable(card, message) {
    field(card, 'version').textContent = message;
    field(card, 'date').textContent = '';
  }

  function isAlphaRelease(release) {
    return /(^|[^a-z])alpha/i.test(release.tag_name || '') || /\balpha\b/i.test(release.name || '');
  }

  function parseVersion(versionStr) {
    var v = String(versionStr || '').trim();
    if (/^[vV]/.test(v)) { v = v.slice(1).trim(); }
    var parts = v.split('.');
    var numbers = [];
    var suffix = '';
    for (var i = 0; i < parts.length; i++) {
      var m = /^([0-9]+)(.*)$/.exec(parts[i]);
      if (m) {
        numbers.push(parseInt(m[1], 10) || 0);
        if (m[2]) { suffix = m[2].trim(); }
      } else {
        numbers.push(0);
        suffix = parts[i].trim();
      }
    }
    var upper = suffix.toUpperCase();
    var isPre = upper.indexOf('BETA') !== -1 || upper.indexOf('RC') !== -1 || upper.indexOf('ALPHA') !== -1;
    return { numbers: numbers, suffix: suffix, isPreRelease: isPre };
  }

  function preReleasePriority(suffix) {
    var u = suffix.toUpperCase();
    if (u.indexOf('RC') !== -1) { return 3; }
    if (u.indexOf('BETA') !== -1) { return 2; }
    if (u.indexOf('ALPHA') !== -1) { return 1; }
    return 0;
  }

  function compareVersions(aStr, bStr) {
    var a = parseVersion(aStr);
    var b = parseVersion(bStr);
    var maxLen = Math.max(a.numbers.length, b.numbers.length);
    for (var i = 0; i < maxLen; i++) {
      var n1 = i < a.numbers.length ? a.numbers[i] : 0;
      var n2 = i < b.numbers.length ? b.numbers[i] : 0;
      if (n1 !== n2) { return n1 - n2; }
    }
    if (a.suffix.toLowerCase() === b.suffix.toLowerCase()) { return 0; }
    if (!a.suffix && b.isPreRelease) { return 1; }
    if (a.isPreRelease && !b.suffix) { return -1; }
    if (!a.suffix && !b.isPreRelease && b.suffix) { return -1; }
    if (a.suffix && !a.isPreRelease && !b.suffix) { return 1; }
    if (a.isPreRelease && b.isPreRelease) {
      var p1 = preReleasePriority(a.suffix);
      var p2 = preReleasePriority(b.suffix);
      if (p1 !== p2) { return p1 - p2; }
    }
    var m1 = /^(.*?)([0-9]+)$/.exec(a.suffix);
    var m2 = /^(.*?)([0-9]+)$/.exec(b.suffix);
    if (m1 && m2) {
      var cmp = m1[1].toLowerCase().localeCompare(m2[1].toLowerCase());
      if (cmp !== 0) { return cmp; }
      return parseInt(m1[2], 10) - parseInt(m2[2], 10);
    }
    return a.suffix.toLowerCase().localeCompare(b.suffix.toLowerCase());
  }

  function byVersionThenDateDesc(a, b) {
    var vCmp = compareVersions(b.tag_name, a.tag_name);
    if (vCmp !== 0) { return vCmp; }
    return new Date(b.published_at) - new Date(a.published_at);
  }

  var stableCard = document.getElementById('stable');
  var betaCard = document.getElementById('beta');
  var alphaSection = document.getElementById('alpha-section');
  var alphaCard = document.getElementById('alpha');

  fetch(API, { headers: { 'Accept': 'application/vnd.github+json' } })
    .then(function (r) {
      if (!r.ok) { throw new Error('HTTP ' + r.status); }
      return r.json();
    })
    .then(function (releases) {
      // Only consider CanReg5 application releases (tags starting with "v"), not helper tags such as r-runtime-v1.
      releases = releases.filter(function (r) { return !r.draft && /^v\d/.test(r.tag_name); });

      var stable = releases.filter(function (r) { return !r.prerelease; }).sort(byVersionThenDateDesc)[0];
      var beta = releases.filter(function (r) { return r.prerelease && !isAlphaRelease(r); }).sort(byVersionThenDateDesc)[0];
      var alpha = releases.filter(function (r) { return r.prerelease && isAlphaRelease(r); }).sort(byVersionThenDateDesc)[0];

      if (stable) { fill(stableCard, stable); } else { unavailable(stableCard, 'No stable release found'); }

      var showBeta = beta && (!stable || compareVersions(beta.tag_name, stable.tag_name) > 0);
      if (showBeta) {
        fill(betaCard, beta);
      } else {
        unavailable(betaCard, 'No newer pre-release available');
        betaCard.classList.add('inactive');
      }

      var showAlpha = alpha &&
        (!stable || compareVersions(alpha.tag_name, stable.tag_name) > 0) &&
        (!beta || compareVersions(alpha.tag_name, beta.tag_name) > 0);
      if (showAlpha) {
        alphaSection.classList.remove('hidden');
        fill(alphaCard, alpha);
      } else if (alphaSection) {
        alphaSection.classList.add('hidden');
      }
    })
    .catch(function () {
      unavailable(stableCard, 'See latest release on GitHub');
      unavailable(betaCard, 'See all releases on GitHub');
    });
})();

