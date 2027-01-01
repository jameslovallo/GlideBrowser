package com.example.web

/**
 * Read-only JavaScript snippets evaluated via WebView.evaluateJavascript
 * (no JavascriptInterface exposed to web content).
 */
object WebPageScripts {
    private const val FIXED_HEIGHT_FN_JS: String = """
          function detectFixedHeight() {
            var vh = window.innerHeight || 0;
            var vw = window.innerWidth || 0;
            var docEl = document.documentElement;
            var body = document.body;
            if (vh < 200 || vw < 100 || !docEl || !body || body.children.length === 0) return false;

            // 1. Locked viewport root (e.g. 100vh/100dvh app shells with overflow-y hidden/clip).
            var htmlCs = window.getComputedStyle(docEl);
            var bodyCs = window.getComputedStyle(body);
            var htmlOv = (htmlCs && htmlCs.overflowY) || 'visible';
            var bodyOv = (bodyCs && bodyCs.overflowY) || 'visible';
            var htmlLocked = htmlOv === 'hidden' || htmlOv === 'clip';
            var bodyLocked = bodyOv === 'hidden' || bodyOv === 'clip';
            if (htmlLocked || (htmlOv === 'visible' && bodyLocked)) {
              return true;
            }

            function isVisible(cs) {
              if (!cs || cs.display === 'none' || cs.visibility === 'hidden') return false;
              var op = parseFloat(cs.opacity);
              return isNaN(op) || op >= 0.1;
            }

            function isBottomNavElement(el, cs) {
              if (!el || !el.getBoundingClientRect) return false;
              if (!isVisible(cs)) return false;
              var pos = cs.position;
              if (pos !== 'fixed' && pos !== 'sticky') return false;

              var rect = el.getBoundingClientRect();
              if (
                rect.height < 34 ||
                rect.height > 140 ||
                rect.width < vw * 0.6 ||
                rect.bottom < vh - 20 ||
                rect.top < vh - 190 ||
                rect.top >= vh - 8
              ) {
                return false;
              }

              var role = (el.getAttribute && (el.getAttribute('role') || '').toLowerCase()) || '';
              if (role === 'dialog' || role === 'alertdialog') return false;

              var tag = (el.tagName || '').toLowerCase();
              var meta = (
                (el.id || '') + ' ' +
                (typeof el.className === 'string' ? el.className : '') + ' ' +
                (el.getAttribute && el.getAttribute('aria-label') || '')
              ).toLowerCase();

              // Ignore tall cookie/consent popups containing paragraph copy.
              if (meta.indexOf('cookie') !== -1 || meta.indexOf('consent') !== -1 || meta.indexOf('gdpr') !== -1) {
                return false;
              }
              var pEl = el.querySelector && el.querySelector('p');
              if (pEl && (pEl.innerText || '').trim().length > 120) {
                return false;
              }

              // Strong semantic signals for bottom navigation bars.
              if (
                tag === 'nav' ||
                role === 'navigation' ||
                role === 'tablist' ||
                role === 'menubar' ||
                role === 'toolbar'
              ) {
                return true;
              }
              if (
                /(^|[^a-z])(nav|navbar|tabbar|bottom-?nav|bottom-?bar|bottom-?tabs|app-?bar|dock|toolbar|menubar|pivot-?bar)([^a-z]|$)/i.test(meta)
              ) {
                return true;
              }

              // Fallback: fixed/sticky bottom bar holding multiple interactive navigation controls.
              var controls = el.querySelectorAll
                ? el.querySelectorAll('a, button, [role="tab"], [role="button"], [role="link"]')
                : [];
              if (controls.length >= 2) {
                return true;
              }
              return false;
            }

            // 2. Hit-test along the bottom strip (O(1) even on massive SPAs with thousands of nodes).
            var samplePoints = [
              [Math.round(vw * 0.5), Math.max(1, vh - 16)],
              [Math.round(vw * 0.2), Math.max(1, vh - 16)],
              [Math.round(vw * 0.8), Math.max(1, vh - 16)],
              [Math.round(vw * 0.5), Math.max(1, vh - 40)]
            ];
            var seen = [];
            for (var p = 0; p < samplePoints.length; p++) {
              var stack = document.elementsFromPoint
                ? document.elementsFromPoint(samplePoints[p][0], samplePoints[p][1])
                : [document.elementFromPoint(samplePoints[p][0], samplePoints[p][1])];
              for (var s = 0; s < stack.length && s < 12; s++) {
                var cur = stack[s];
                var depth = 0;
                while (cur && cur !== body && cur !== docEl && depth < 14) {
                  if (seen.indexOf(cur) === -1) {
                    seen.push(cur);
                    var cs = window.getComputedStyle(cur);
                    if (isBottomNavElement(cur, cs)) {
                      return true;
                    }
                  }
                  cur = cur.parentElement;
                  depth++;
                }
              }
            }

            // 3. Semantic query backup for fixed bottom nav bars that may sit slightly transparent or inset.
            var semanticEls = body.querySelectorAll(
              'nav, footer, [role="navigation"], [role="tablist"], [role="menubar"], [role="toolbar"]'
            );
            var semLimit = Math.min(semanticEls.length, 40);
            for (var k = 0; k < semLimit; k++) {
              var sel = semanticEls[k];
              if (seen.indexOf(sel) !== -1) continue;
              if (isBottomNavElement(sel, window.getComputedStyle(sel))) {
                return true;
              }
            }

            // 4. Non-scrolling document with a full-viewport inner scrolling shell.
            var docScrollH = Math.max(docEl.scrollHeight || 0, body.scrollHeight || 0);
            if (docScrollH <= vh + 8) {
              var centerStack = document.elementsFromPoint
                ? document.elementsFromPoint(Math.round(vw * 0.5), Math.round(vh * 0.5))
                : [document.elementFromPoint(Math.round(vw * 0.5), Math.round(vh * 0.5))];
              for (var c = 0; c < centerStack.length && c < 12; c++) {
                var node = centerStack[c];
                var d = 0;
                while (node && node !== body && node !== docEl && d < 12) {
                  var ncs = window.getComputedStyle(node);
                  if (isVisible(ncs)) {
                    var nrect = node.getBoundingClientRect();
                    if (
                      nrect.height >= vh * 0.85 &&
                      nrect.width >= vw * 0.85 &&
                      nrect.bottom >= vh - 8 &&
                      nrect.top <= 16
                    ) {
                      var novY = ncs.overflowY;
                      if ((novY === 'auto' || novY === 'scroll') && node.scrollHeight > node.clientHeight + 8) {
                        return true;
                      }
                      if ((ncs.position === 'fixed' || ncs.position === 'absolute') && (novY === 'hidden' || novY === 'clip')) {
                        return true;
                      }
                    }
                  }
                  node = node.parentElement;
                  d++;
                }
              }
            }
            return false;
          }
    """

    /**
     * Extracts web manifest URL, favicon candidates (ordered best-first),
     * theme-color meta tag, fixed-height viewport state, and the background color
     * of any fixed/sticky header behind the top edge of the viewport.
     */
    const val EXTRACT_METADATA_AND_COLOR_JS: String = """
        (function() {
          function isOpaque(c) {
            if (!c || c === 'transparent' || c === 'rgba(0, 0, 0, 0)') return false;
            var m = c.match(/rgba\(\s*\d+\s*,\s*\d+\s*,\s*\d+\s*,\s*([0-9.]+)\s*\)/i);
            if (m && parseFloat(m[1]) < 0.85) return false;
            return true;
          }
          function findTopColor() {
            var w = window.innerWidth || 360;
            var points = [
              [Math.round(w * 0.5), 4],
              [Math.round(w * 0.2), 4],
              [Math.round(w * 0.8), 4]
            ];
            for (var p = 0; p < points.length; p++) {
              var el = document.elementFromPoint(points[p][0], points[p][1]);
              var cur = el;
              var depth = 0;
              while (cur && depth < 12) {
                var cs = window.getComputedStyle(cur);
                if (cs && isOpaque(cs.backgroundColor)) {
                  return cs.backgroundColor;
                }
                cur = cur.parentElement;
                depth++;
              }
            }
            var fixed = document.querySelector('header, nav, [role="banner"]');
            if (fixed) {
              var fcs = window.getComputedStyle(fixed);
              if (fcs && isOpaque(fcs.backgroundColor)) {
                return fcs.backgroundColor;
              }
            }
            var meta = document.querySelector('meta[name="theme-color"]');
            if (meta && meta.content) return meta.content;
            if (document.body) {
              var bcs = window.getComputedStyle(document.body);
              if (bcs && isOpaque(bcs.backgroundColor)) return bcs.backgroundColor;
            }
            if (document.documentElement) {
              var dcs = window.getComputedStyle(document.documentElement);
              if (dcs && isOpaque(dcs.backgroundColor)) return dcs.backgroundColor;
            }
            return '';
          }
          $FIXED_HEIGHT_FN_JS
          var manifestEl = document.querySelector('link[rel="manifest" i]');
          var manifestUrl = manifestEl ? manifestEl.href : '';
          var iconLinks = document.querySelectorAll(
            'link[rel="apple-touch-icon" i], link[rel="apple-touch-icon-precomposed" i], link[rel="icon" i], link[rel="shortcut icon" i]'
          );
          var favicons = [];
          for (var i = 0; i < iconLinks.length; i++) {
            var href = iconLinks[i].href;
            if (href && favicons.indexOf(href) === -1) {
              var rel = (iconLinks[i].rel || '').toLowerCase();
              var sizeStr = (iconLinks[i].getAttribute('sizes') || '').split('x')[0];
              var sizeNum = parseInt(sizeStr, 10) || 0;
              var score = (rel.indexOf('apple-touch-icon') >= 0 ? 500 : 100) + Math.min(sizeNum, 256);
              if (href.toLowerCase().indexOf('.svg') >= 0) score -= 400;
              favicons.push({ url: href, score: score });
            }
          }
          favicons.sort(function(a, b) { return b.score - a.score; });
          var orderedFavicons = favicons.map(function(f) { return f.url; }).slice(0, 6);
          return JSON.stringify({
            title: document.title || '',
            manifestUrl: manifestUrl,
            favicons: orderedFavicons,
            navColor: findTopColor(),
            isFixedHeight: detectFixedHeight()
          });
        })();
    """

    /**
     * Standalone check run after load settles and on SPA route updates to detect
     * fixed-height app shells or locked viewports that need bottom navigation clearance.
     */
    const val DETECT_FIXED_HEIGHT_JS: String = """
        (function() {
          $FIXED_HEIGHT_FN_JS
          return detectFixedHeight() ? 'true' : 'false';
        })();
    """

    /**
     * Fast color-only check evaluated while scrolling so sticky navigation bars
     * transitioning between transparent and solid update the status bar smoothly.
     */
    const val EXTRACT_NAV_COLOR_JS: String = """
        (function() {
          function isOpaque(c) {
            if (!c || c === 'transparent' || c === 'rgba(0, 0, 0, 0)') return false;
            var m = c.match(/rgba\(\s*\d+\s*,\s*\d+\s*,\s*\d+\s*,\s*([0-9.]+)\s*\)/i);
            if (m && parseFloat(m[1]) < 0.85) return false;
            return true;
          }
          var w = window.innerWidth || 360;
          var el = document.elementFromPoint(Math.round(w * 0.5), 4);
          var cur = el;
          var depth = 0;
          while (cur && depth < 12) {
            var cs = window.getComputedStyle(cur);
            if (cs && isOpaque(cs.backgroundColor)) {
              return cs.backgroundColor;
            }
            cur = cur.parentElement;
            depth++;
          }
          var meta = document.querySelector('meta[name="theme-color"]');
          if (meta && meta.content) return meta.content;
          if (document.body) {
            var bcs = window.getComputedStyle(document.body);
            if (bcs && isOpaque(bcs.backgroundColor)) return bcs.backgroundColor;
          }
          return '';
        })();
    """

    /**
     * Extracts clean structured article content for Glide Reading Mode.
     */
    const val EXTRACT_ARTICLE_JS: String = """
        (function() {
          var root =
            document.querySelector('article') ||
            document.querySelector('main') ||
            document.querySelector('[role="main"]') ||
            document.body;
          if (!root) return JSON.stringify({ title: document.title || '', blocks: [] });

          var titleEl = document.querySelector('h1');
          var title = (titleEl && titleEl.innerText ? titleEl.innerText.trim() : '') || document.title || '';

          var bylineEl = document.querySelector('[rel="author"], .author, .byline, meta[name="author"]');
          var byline = '';
          if (bylineEl) {
            byline = bylineEl.tagName === 'META' ? (bylineEl.content || '') : (bylineEl.innerText || '');
            byline = byline.trim();
          }

          var siteMeta = document.querySelector('meta[property="og:site_name"]');
          var siteName = (siteMeta && siteMeta.content) ? siteMeta.content.trim() : location.hostname.replace(/^www\./, '');

          var skipSelector = 'nav, header, footer, aside, script, style, noscript, form, button, svg, [role="navigation"], [aria-hidden="true"]';
          var nodes = root.querySelectorAll('h2, h3, p, blockquote, li');
          var blocks = [];
          var seen = {};
          var wordCount = 0;

          for (var i = 0; i < nodes.length && blocks.length < 180; i++) {
            var n = nodes[i];
            if (n.closest(skipSelector)) continue;
            var txt = (n.innerText || '').replace(/\s+/g, ' ').trim();
            if (txt.length < (n.tagName === 'H2' || n.tagName === 'H3' ? 2 : 24)) continue;
            if (seen[txt]) continue;
            seen[txt] = true;
            var tag = n.tagName.toLowerCase();
            var type = (tag === 'h2' || tag === 'h3') ? 'h' : (tag === 'blockquote' ? 'q' : (tag === 'li' ? 'li' : 'p'));
            blocks.push({ type: type, text: txt });
            wordCount += txt.split(' ').length;
          }

          var readMinutes = Math.max(1, Math.round(wordCount / 220));
          return JSON.stringify({
            title: title,
            byline: byline,
            siteName: siteName,
            readMinutes: readMinutes,
            blocks: blocks
          });
        })();
    """

    /**
     * Hit-tests for an actively playing <video> under normalized viewport coordinates (0..1).
     * A video only matches when its own bounding box contains the press point and the topmost
     * element at that point belongs to the same player (the video, an overlay inside the video,
     * or a shared player container). This rejects unrelated overlays and stacked videos. Same-
     * origin iframes are searched only when the press lands inside the frame at that point.
     * Pauses the matched in-page video so audio does not double, and reports direct stream URLs
     * plus recently loaded media resources so the app can play the stream natively. If the press
     * lands on a cross-origin iframe (whose document cannot be inspected), returns an
     * iframePress marker instead.
     */
    fun hitTestPlayingVideoJs(normX: Double, normY: Double): String {
        val safeX = normX.coerceIn(0.0, 1.0)
        val safeY = normY.coerceIn(0.0, 1.0)
        return """
            (function() {
              var vv = window.visualViewport;
              var viewLeft = (vv && vv.offsetLeft) || 0;
              var viewTop = (vv && vv.offsetTop) || 0;
              var viewWidth = (vv && vv.width) || window.innerWidth || 0;
              var viewHeight = (vv && vv.height) || window.innerHeight || 0;
              // Convert the normalized press point to layout-viewport coordinates used by
              // getBoundingClientRect and elementFromPoint.
              var x = viewLeft + $safeX * viewWidth;
              var y = viewTop + $safeY * viewHeight;

              function isHttp(u) {
                return typeof u === 'string' && /^https?:/i.test(u);
              }

              function isMediaUrl(u) {
                if (!isHttp(u)) return false;
                var clean = u.split('#')[0].split('?')[0].toLowerCase();
                return /\.(m3u8|m3u|mpd|mp4|m4v|webm|mkv|mov|ogv|3gp)$/.test(clean);
              }

              function collectResources(win, out) {
                try {
                  var entries = win.performance && win.performance.getEntriesByType
                    ? win.performance.getEntriesByType('resource')
                    : [];
                  for (var i = entries.length - 1; i >= 0 && out.length < 16; i--) {
                    var n = entries[i] && entries[i].name;
                    if (n && isMediaUrl(n) && out.indexOf(n) === -1) out.push(n);
                  }
                } catch (_) {}
              }

              function collectResourcesDeep(doc, out) {
                try { collectResources(doc.defaultView || window, out); } catch (_) {}
                try {
                  var frames = doc.querySelectorAll('iframe, frame');
                  for (var i = 0; i < frames.length && out.length < 16; i++) {
                    try {
                      var sub = frames[i].contentDocument;
                      if (sub) collectResourcesDeep(sub, out);
                    } catch (_) {}
                  }
                } catch (_) {}
              }

              function parentOf(el) {
                if (!el) return null;
                return el.parentElement || (el.parentNode && el.parentNode.host) || null;
              }

              function topElementAt(doc, px, py) {
                var el = null;
                try {
                  el = doc.elementFromPoint ? doc.elementFromPoint(px, py) : null;
                } catch (_) { el = null; }
                var guard = 0;
                while (el && el.shadowRoot && guard < 8) {
                  var inner = null;
                  try {
                    inner = el.shadowRoot.elementFromPoint
                      ? el.shadowRoot.elementFromPoint(px, py)
                      : null;
                  } catch (_) { inner = null; }
                  if (!inner || inner === el) break;
                  el = inner;
                  guard++;
                }
                return el;
              }

              function frameUnderPoint(doc, px, py) {
                var stack = [];
                try {
                  stack = doc.elementsFromPoint ? doc.elementsFromPoint(px, py) : [];
                } catch (_) { stack = []; }
                for (var i = 0; i < stack.length; i++) {
                  var node = stack[i];
                  var depth = 0;
                  while (node && node !== doc.body && node !== doc.documentElement && depth < 20) {
                    var tag = (node.tagName || '').toUpperCase();
                    if (tag === 'IFRAME' || tag === 'FRAME') {
                      var r = node.getBoundingClientRect();
                      if (px >= r.left && px <= r.right && py >= r.top && py <= r.bottom) {
                        return node;
                      }
                      break;
                    }
                    node = parentOf(node);
                    depth++;
                  }
                }
                var cur = topElementAt(doc, px, py);
                var steps = 0;
                while (cur && cur !== doc.body && cur !== doc.documentElement && steps < 20) {
                  var ctag = (cur.tagName || '').toUpperCase();
                  if (ctag === 'IFRAME' || ctag === 'FRAME') return cur;
                  cur = parentOf(cur);
                  steps++;
                }
                return null;
              }

              function findVideoInDocument(doc, px, py) {
                var candidates = [];
                try {
                  var videos = doc.querySelectorAll('video');
                  for (var i = 0; i < videos.length; i++) {
                    var v = videos[i];
                    if (!v) continue;
                    try {
                      if (v.paused || v.ended || v.readyState < 2) continue;
                    } catch (_) { continue; }
                    var r = v.getBoundingClientRect();
                    if (r.width < 60 || r.height < 40) continue;
                    // The video element itself must contain the press point.
                    if (px >= r.left && px <= r.right && py >= r.top && py <= r.bottom) {
                      candidates.push(v);
                    }
                  }
                } catch (_) {}

                if (candidates.length > 0) {
                  var top = topElementAt(doc, px, py);
                  if (!top) return { video: candidates[0], crossOrigin: false };
                  // A press on the video or on an overlay inside the video counts.
                  for (var c = 0; c < candidates.length; c++) {
                    var cand = candidates[c];
                    if (top === cand) return { video: cand, crossOrigin: false };
                    try {
                      if (cand.contains(top)) return { video: cand, crossOrigin: false };
                    } catch (_) {}
                  }
                  // Otherwise the topmost element must share a player container with a
                  // candidate. Do not climb past body/html, or every element would match.
                  var cur = top;
                  var steps = 0;
                  while (cur && cur !== doc.body && cur !== doc.documentElement && steps < 40) {
                    for (var k = 0; k < candidates.length; k++) {
                      try {
                        if (cur.contains(candidates[k])) {
                          return { video: candidates[k], crossOrigin: false };
                        }
                      } catch (_) {}
                    }
                    cur = parentOf(cur);
                    steps++;
                  }
                  // An unrelated element covers every candidate at the press point.
                  return { video: null, crossOrigin: false };
                }

                // No inspectable playing video under the point. Descend only into the frame
                // that is actually under the press point.
                var frameEl = frameUnderPoint(doc, px, py);
                if (!frameEl) return { video: null, crossOrigin: false };
                var subDoc = null;
                try { subDoc = frameEl.contentDocument; } catch (_) { subDoc = null; }
                if (!subDoc) return { video: null, crossOrigin: true };
                var fr = frameEl.getBoundingClientRect();
                var frameX = px - fr.left - (frameEl.clientLeft || 0);
                var frameY = py - fr.top - (frameEl.clientTop || 0);
                return findVideoInDocument(subDoc, frameX, frameY);
              }

              function directUrlOf(v) {
                try {
                  if (isHttp(v.currentSrc)) return v.currentSrc;
                } catch (_) {}
                try {
                  if (isHttp(v.src)) return v.src;
                } catch (_) {}
                try {
                  var sources = v.querySelectorAll('source');
                  for (var s = 0; s < sources.length; s++) {
                    if (isHttp(sources[s].src)) return sources[s].src;
                  }
                } catch (_) {}
                return '';
              }

              function extractBalancedJsonAt(text, openIndex) {
                if (openIndex < 0 || openIndex >= text.length) return '';
                var open = text[openIndex];
                if (open !== '{' && open !== '[') return '';
                var depth = 0;
                var inString = false;
                var escaped = false;
                for (var index = openIndex; index < text.length; index++) {
                  var ch = text[index];
                  if (inString) {
                    if (escaped) {
                      escaped = false;
                    } else if (ch === '\\') {
                      escaped = true;
                    } else if (ch === '"') {
                      inString = false;
                    }
                    continue;
                  }
                  if (ch === '"') {
                    inString = true;
                  } else if (ch === '{' || ch === '[') {
                    depth += 1;
                  } else if (ch === '}' || ch === ']') {
                    depth -= 1;
                    if (depth === 0) return text.slice(openIndex, index + 1);
                  }
                }
                return '';
              }

              function interpretStripchatState(state) {
                if (!state || typeof state !== 'object') return null;
                var viewCam = state.viewCam;
                if (!viewCam || typeof viewCam !== 'object') return null;
                var model = viewCam.model;
                if (!model || typeof model !== 'object') return null;
                var id = '';
                if (typeof model.id === 'string') {
                  id = model.id.trim();
                } else if (typeof model.id === 'number' && isFinite(model.id)) {
                  id = String(Math.trunc(model.id));
                }
                var config = state.configV3 && typeof state.configV3 === 'object' ? state.configV3 : {};
                var initialCommon = config.initialCommon && typeof config.initialCommon === 'object' ? config.initialCommon : null;
                var statics = config['static'] && typeof config['static'] === 'object' ? config['static'] : null;
                var host = '';
                if (initialCommon && typeof initialCommon.hlsStreamHost === 'string' && initialCommon.hlsStreamHost.trim()) {
                  host = initialCommon.hlsStreamHost.trim();
                } else if (statics && typeof statics.hlsStreamHost === 'string' && statics.hlsStreamHost.trim()) {
                  host = statics.hlsStreamHost.trim();
                } else if (initialCommon && typeof initialCommon.defaultHlsStreamHost === 'string' && initialCommon.defaultHlsStreamHost.trim()) {
                  host = initialCommon.defaultHlsStreamHost.trim();
                }
                return {
                  modelId: id,
                  streamName: typeof viewCam.streamName === 'string' ? viewCam.streamName.trim() : '',
                  username: typeof model.username === 'string' ? model.username : '',
                  name: typeof model.name === 'string' ? model.name : '',
                  isLive: model.isLive === true,
                  status: typeof model.status === 'string' ? model.status : '',
                  hlsStreamHost: host
                };
              }

              function stripchatInfoMatchesLocation(info) {
                if (!info) return false;
                var username = typeof info.username === 'string' ? info.username.trim().toLowerCase() : '';
                if (!username) return true;
                try {
                  var pathname = typeof location.pathname === 'string' ? location.pathname : '';
                  if (!pathname) return true;
                  var segments = pathname.split('/').filter(Boolean);
                  for (var i = 0; i < segments.length; i++) {
                    var segment = segments[i];
                    try { segment = decodeURIComponent(segment); } catch (_) {}
                    if (segment.toLowerCase() === username) return true;
                  }
                  return false;
                } catch (_) {
                  return true;
                }
              }

              function extractStripchatInfoFromText(text) {
                if (typeof text !== 'string' || text.indexOf('__PRELOADED_STATE__') === -1) return null;
                var marker = /__PRELOADED_STATE__\s*=/g;
                var match;
                while ((match = marker.exec(text)) !== null) {
                  var afterMarker = match.index + match[0].length;
                  var braceIndex = text.indexOf('{', afterMarker);
                  if (braceIndex < 0) break;
                  if (text.slice(afterMarker, braceIndex).trim() !== '') continue;
                  var stateText = extractBalancedJsonAt(text, braceIndex);
                  if (!stateText) continue;
                  try {
                    var info = interpretStripchatState(JSON.parse(stateText));
                    if (info) return info;
                  } catch (_) {}
                }
                return null;
              }

              function extractStripchatInfo() {
                var scHost = (location.hostname || '').toLowerCase();
                if (scHost !== 'stripchat.com' && scHost.slice(-14) !== '.stripchat.com') return null;
                try {
                  if (window.__PRELOADED_STATE__) {
                    var winInfo = interpretStripchatState(window.__PRELOADED_STATE__);
                    if (winInfo && stripchatInfoMatchesLocation(winInfo)) return winInfo;
                  }
                } catch (_) {}
                try {
                  var scripts = document.querySelectorAll('script');
                  for (var i = 0; i < scripts.length; i++) {
                    var text = scripts[i] && typeof scripts[i].textContent === 'string' ? scripts[i].textContent : '';
                    if (text.indexOf('__PRELOADED_STATE__') === -1) continue;
                    var info = extractStripchatInfoFromText(text);
                    if (info && stripchatInfoMatchesLocation(info)) return info;
                  }
                } catch (_) {}
                try {
                  var html = document.documentElement ? document.documentElement.innerHTML : '';
                  var htmlInfo = extractStripchatInfoFromText(html);
                  return htmlInfo && stripchatInfoMatchesLocation(htmlInfo) ? htmlInfo : null;
                } catch (_) {
                  return null;
                }
              }

              var found = findVideoInDocument(document, x, y);
              var match = found.video;
              if (match) {
                var currentTime = isFinite(match.currentTime) ? match.currentTime : 0;
                var vw = match.videoWidth || 16;
                var vh = match.videoHeight || 9;
                var isLive = false;
                try {
                  if (match.duration === Infinity) isLive = true;
                } catch (_) {}
                try {
                  var ytPlayer = match.closest ? match.closest('.html5-video-player') : null;
                  if (ytPlayer && ytPlayer.querySelector('.ytp-live')) isLive = true;
                } catch (_) {}
                var resources = [];
                collectResourcesDeep(match.ownerDocument || document, resources);
                try { match.pause(); } catch (_) {}
                return JSON.stringify({
                  currentTime: currentTime,
                  width: vw,
                  height: vh,
                  pageUrl: location.href || '',
                  title: document.title || '',
                  isLive: isLive,
                  streamUrl: directUrlOf(match),
                  resourceUrls: resources,
                  stripchat: extractStripchatInfo()
                });
              }

              // No inspectable video under the point. If the press is over a cross-origin
              // iframe (for example an embed), tell the app so it can use a stream that frame
              // requested.
              if (found.crossOrigin) {
                return JSON.stringify({
                  iframePress: true,
                  currentTime: 0,
                  width: 16,
                  height: 9,
                  pageUrl: location.href || '',
                  title: document.title || '',
                  isLive: false,
                  streamUrl: '',
                  resourceUrls: [],
                  stripchat: extractStripchatInfo()
                });
              }
              return 'null';
            })();
        """
    }

    /**
     * Checks whether a downward pull gesture starting at normalized viewport coordinates (0..1)
     * should be allowed to trigger pull-to-refresh. Returns 'false' when the touch starts inside
     * an editable text container (textarea, input, contenteditable, textbox), a cross-origin
     * iframe, or a scrollable nested container (or any container already scrolled down).
     */
    fun canPullToRefreshAtJs(normX: Double, normY: Double): String {
        val safeX = normX.coerceIn(0.0, 1.0)
        val safeY = normY.coerceIn(0.0, 1.0)
        return """
            (function() {
              var docEl = document.documentElement;
              var body = document.body;
              var se = document.scrollingElement || docEl;
              if (
                (window.scrollY || 0) > 1 ||
                (se && se.scrollTop > 1) ||
                (body && body.scrollTop > 1)
              ) {
                return 'false';
              }
              var vw = (window.visualViewport && window.visualViewport.width) || window.innerWidth || 0;
              var vh = (window.visualViewport && window.visualViewport.height) || window.innerHeight || 0;
              if (vw <= 0 || vh <= 0) return 'true';
              var curX = $safeX * vw;
              var curY = $safeY * vh;

              function isTextControl(el) {
                if (!el || el.nodeType !== 1) return false;
                var tag = (el.tagName || '').toUpperCase();
                if (tag === 'TEXTAREA' || tag === 'INPUT' || tag === 'SELECT') return true;
                if (el.isContentEditable) return true;
                var role = (el.getAttribute && (el.getAttribute('role') || '').toLowerCase()) || '';
                return (
                  role === 'textbox' ||
                  role === 'combobox' ||
                  role === 'listbox' ||
                  role === 'searchbox'
                );
              }

              function shouldBlockForElement(el, cs) {
                if (isTextControl(el)) return true;
                if (!cs) return false;
                var ovY = cs.overflowY;
                var isScrollableStyle = ovY === 'auto' || ovY === 'scroll' || ovY === 'overlay';
                if (!isScrollableStyle) return false;
                if (el.scrollHeight <= el.clientHeight + 1) return false;
                if (el.scrollTop > 0) return true;
                var role = (el.getAttribute && (el.getAttribute('role') || '').toLowerCase()) || '';
                if (role === 'dialog' || role === 'alertdialog') return true;
                var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
                if (rect && (rect.height < vh * 0.85 || rect.width < vw * 0.85)) return true;
                if (cs.overscrollBehaviorY === 'contain' || cs.overscrollBehaviorY === 'none') {
                  return true;
                }
                return false;
              }

              var doc = document;
              var el = null;
              var docChain = [];
              for (var depth = 0; depth < 8; depth++) {
                var hit = doc.elementFromPoint ? doc.elementFromPoint(curX, curY) : null;
                if (!hit) break;
                el = hit;
                for (var sDepth = 0; sDepth < 16; sDepth++) {
                  if (!el || !el.shadowRoot || !el.shadowRoot.elementFromPoint) break;
                  var inner = el.shadowRoot.elementFromPoint(curX, curY);
                  if (!inner || inner === el) break;
                  el = inner;
                }
                if (el && (el.tagName || '').toUpperCase() === 'IFRAME') {
                  try {
                    var subDoc = el.contentDocument;
                    if (!subDoc) return 'false';
                    var ir = el.getBoundingClientRect();
                    curX -= ir.left;
                    curY -= ir.top;
                    docChain.push(el);
                    doc = subDoc;
                    continue;
                  } catch (_) {
                    return 'false';
                  }
                }
                break;
              }

              var cur = el;
              var steps = 0;
              while (cur && steps < 48) {
                if (cur.nodeType === 1) {
                  var ownerDoc = cur.ownerDocument || document;
                  var win = ownerDoc.defaultView || window;
                  var isRoot = cur === ownerDoc.documentElement || cur === ownerDoc.body;
                  if (isRoot) {
                    var ownerSe = ownerDoc.scrollingElement || ownerDoc.documentElement;
                    if (
                      (win.scrollY || 0) > 1 ||
                      (ownerSe && ownerSe.scrollTop > 1) ||
                      (ownerDoc.body && ownerDoc.body.scrollTop > 1)
                    ) {
                      return 'false';
                    }
                    if (docChain.length > 0) {
                      cur = docChain.pop();
                      steps++;
                      continue;
                    }
                    break;
                  }
                  var cs = win.getComputedStyle ? win.getComputedStyle(cur) : null;
                  if (shouldBlockForElement(cur, cs)) return 'false';
                  if (cur.parentElement) {
                    cur = cur.parentElement;
                  } else if (cur.parentNode && cur.parentNode.host) {
                    cur = cur.parentNode.host;
                  } else if (docChain.length > 0) {
                    cur = docChain.pop();
                  } else {
                    break;
                  }
                } else if (cur.host) {
                  cur = cur.host;
                } else {
                  break;
                }
                steps++;
              }
              return 'true';
            })();
        """
    }

    /**
     * Checks the currently focused editable element (drilling into shadow roots and same-origin
     * iframes) and scrolls it into view only if the visible viewport (above the soft keyboard)
     * is currently covering it.
     */
    const val ENSURE_FOCUSED_INPUT_VISIBLE_JS: String = """
        (function() {
          try {
            function isEditable(el) {
              if (!el || el.nodeType !== 1) return false;
              var tag = (el.tagName || '').toUpperCase();
              if (tag === 'TEXTAREA' || tag === 'SELECT') return true;
              if (tag === 'INPUT') {
                var type = (el.type || 'text').toLowerCase();
                if (
                  type === 'button' ||
                  type === 'checkbox' ||
                  type === 'radio' ||
                  type === 'hidden' ||
                  type === 'submit' ||
                  type === 'reset' ||
                  type === 'file' ||
                  type === 'image' ||
                  type === 'color' ||
                  type === 'range'
                ) {
                  return false;
                }
                return true;
              }
              if (el.isContentEditable) return true;
              var role = (el.getAttribute && (el.getAttribute('role') || '').toLowerCase()) || '';
              return role === 'textbox' || role === 'searchbox' || role === 'combobox';
            }

            var el = document.activeElement;
            var offsetTop = 0;
            for (var i = 0; i < 16 && el; i++) {
              if (el.shadowRoot && el.shadowRoot.activeElement) {
                el = el.shadowRoot.activeElement;
                continue;
              }
              if ((el.tagName || '').toUpperCase() === 'IFRAME') {
                try {
                  var subDoc = el.contentDocument;
                  if (!subDoc || !subDoc.activeElement) break;
                  var ir = el.getBoundingClientRect();
                  offsetTop += ir.top;
                  el = subDoc.activeElement;
                  continue;
                } catch (_) {
                  break;
                }
              }
              break;
            }

            if (!isEditable(el)) return 'false';
            var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
            if (!rect || (rect.width === 0 && rect.height === 0)) return 'false';

            var vv = window.visualViewport;
            var vh = (vv && vv.height) || window.innerHeight || 0;
            var vTop = (vv && vv.offsetTop) || 0;
            if (vh <= 0) return 'false';

            var topInViewport = rect.top + offsetTop - vTop;
            var bottomInViewport = rect.bottom + offsetTop - vTop;
            var margin = 16;

            if (bottomInViewport > vh - margin || topInViewport < 8) {
              if (el.scrollIntoView) {
                el.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: 'auto' });
              }
              return 'scrolled';
            }
            return 'visible';
          } catch (_) {
            return 'error';
          }
        })();
    """
}
