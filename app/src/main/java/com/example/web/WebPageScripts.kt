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
     * Scans all <video> bounding boxes so transparent player overlays (YouTube, Vimeo, etc.)
     * do not block detection. Pauses the matched in-page video so audio does not double.
     */
    fun hitTestPlayingVideoJs(normX: Double, normY: Double): String {
        val safeX = normX.coerceIn(0.0, 1.0)
        val safeY = normY.coerceIn(0.0, 1.0)
        return """
            (function() {
              var x = $safeX * (window.innerWidth || 0);
              var y = $safeY * (window.innerHeight || 0);
              var videos = document.querySelectorAll('video');
              var match = null;
              var matchRect = null;
              for (var i = 0; i < videos.length; i++) {
                var v = videos[i];
                if (!v || v.paused || v.ended || v.readyState < 2) continue;
                var r = v.getBoundingClientRect();
                if (r.width < 60 || r.height < 40) continue;
                if (x >= r.left - 8 && x <= r.right + 8 && y >= r.top - 8 && y <= r.bottom + 8) {
                  match = v;
                  matchRect = r;
                  break;
                }
              }
              if (!match) return 'null';
              var src = match.currentSrc || match.src || '';
              if (!src) {
                var sourceEl = match.querySelector('source[src]');
                if (sourceEl) src = sourceEl.src || '';
              }
              var currentTime = isFinite(match.currentTime) ? match.currentTime : 0;
              var vw = match.videoWidth || Math.round(matchRect.width) || 16;
              var vh = match.videoHeight || Math.round(matchRect.height) || 9;
              var isBlob = src.indexOf('blob:') === 0;
              var m3u8Candidates = [];
              function pushM3u8(u) {
                if (!u || typeof u !== 'string') return;
                if (u.indexOf('http://') !== 0 && u.indexOf('https://') !== 0) return;
                if (u.toLowerCase().indexOf('.m3u8') === -1) return;
                if (m3u8Candidates.indexOf(u) === -1) m3u8Candidates.push(u);
              }
              pushM3u8(src);
              var sources = match.querySelectorAll('source[src]');
              for (var s = 0; s < sources.length; s++) {
                pushM3u8(sources[s].src);
              }
              try {
                if (window.performance && typeof performance.getEntriesByType === 'function') {
                  var entries = performance.getEntriesByType('resource');
                  for (var e = entries.length - 1; e >= 0 && m3u8Candidates.length < 10; e--) {
                    var name = entries[e] && entries[e].name;
                    pushM3u8(name);
                  }
                }
              } catch (_) {}
              try { match.pause(); } catch (_) {}
              return JSON.stringify({
                src: src,
                currentTime: currentTime,
                width: vw,
                height: vh,
                pageUrl: location.href || '',
                title: document.title || '',
                isBlob: isBlob,
                m3u8Candidates: m3u8Candidates
              });
            })();
        """
    }

    /**
     * Used strictly inside the dedicated popout fallback WebView (for blob:/MSE videos)
     * to isolate the primary video full-bleed, seek to the captured timestamp, and keep it playing.
     */
    fun isolateVideoJs(startSeconds: Double): String {
        val safeStart = if (startSeconds.isFinite() && startSeconds > 0.0) startSeconds else 0.0
        return """
            (function() {
              var videos = document.querySelectorAll('video');
              if (!videos || videos.length === 0) return 'false';
              var best = null;
              var bestArea = 0;
              for (var i = 0; i < videos.length; i++) {
                var v = videos[i];
                var r = v.getBoundingClientRect();
                var area = Math.max(1, r.width) * Math.max(1, r.height);
                if (area > bestArea) {
                  bestArea = area;
                  best = v;
                }
              }
              if (!best) return 'false';
              for (var j = 0; j < videos.length; j++) {
                var other = videos[j];
                if (other !== best) {
                  try {
                    other.pause();
                    other.preload = 'none';
                  } catch (_) {}
                }
              }
              var styleId = 'glide-popout-video-style';
              if (!document.getElementById(styleId)) {
                var style = document.createElement('style');
                style.id = styleId;
                style.textContent = 'html, body { margin: 0 !important; padding: 0 !important; overflow: hidden !important; background: #000 !important; width: 100vw !important; height: 100vh !important; }';
                (document.head || document.documentElement).appendChild(style);
              }
              best.style.setProperty('position', 'fixed', 'important');
              best.style.setProperty('inset', '0', 'important');
              best.style.setProperty('top', '0', 'important');
              best.style.setProperty('left', '0', 'important');
              best.style.setProperty('width', '100vw', 'important');
              best.style.setProperty('height', '100vh', 'important');
              best.style.setProperty('max-width', 'none', 'important');
              best.style.setProperty('max-height', 'none', 'important');
              best.style.setProperty('object-fit', 'contain', 'important');
              best.style.setProperty('background', '#000', 'important');
              best.style.setProperty('z-index', '2147483647', 'important');
              best.style.setProperty('transform', 'none', 'important');
              best.controls = false;
              best.playsInline = true;
              if ($safeStart > 0.5 && Math.abs((best.currentTime || 0) - $safeStart) > 2) {
                try { best.currentTime = $safeStart; } catch (_) {}
              }
              try {
                var p = best.play();
                if (p && typeof p.catch === 'function') p.catch(function() {});
              } catch (_) {}
              return 'true';
            })();
        """
    }
}
