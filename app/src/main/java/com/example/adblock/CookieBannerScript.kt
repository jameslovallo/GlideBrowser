package com.example.adblock

/**
 * Script injected into pages to accept cookie consent banners. It first tries well-known CMP
 * accept buttons, then falls back to visible buttons with accept-like text inside a consent
 * container. It gives up after about 11 seconds and never throws into the page.
 */
object CookieBannerScript {
    val AUTO_ACCEPT_JS: String =
        """
        (function() {
          try {
            if (window.__glideCookieAcceptStarted) return;
            window.__glideCookieAcceptStarted = true;
            var knownSelectors = [
              '#onetrust-accept-btn-handler',
              '#CybotCookiebotDialogBodyLevelButtonLevelOptinAllowAll',
              '#CybotCookiebotDialogBodyButtonAccept',
              '#didomi-notice-agree-button',
              '#uc-accept-all-button',
              'button[data-testid="uc-accept-all-button"]',
              '#truste-consent-button',
              '.qc-cmp2-summary-buttons button[mode="primary"]',
              '.osano-cm-accept-all',
              '.cmplz-accept',
              '.cc-btn.cc-allow',
              '.cc-allow',
              '#BorlabsCookieButtonAll',
              '.klaro .cm-btn-success',
              '.cky-btn-accept',
              '#cookie-accept',
              '#accept-cookie',
              '.cookie-accept'
            ];
            var acceptWords = /^(accept( all)?( cookies| and continue)?|allow all( cookies)?|allow cookies|i accept|i agree|agree( and continue| & continue)?|yes, i agree|got it|ok(ay)?|consent|aceptar( todo)?|tout accepter|alle akzeptieren|accetta( tutto)?|aceitar( tudo)?|alles accepteren)$/i;
            var contextWords = /(cookie|consent|gdpr|ccpa|cmp|privacy|onetrust|didomi|usercentrics|quantcast|osano|borlabs|klaro|complianz|truste)/i;

            function isVisible(el) {
              if (!el || !el.getBoundingClientRect) return false;
              var rect = el.getBoundingClientRect();
              if (rect.width < 2 || rect.height < 2) return false;
              var cs = null;
              try { cs = window.getComputedStyle(el); } catch (e) {}
              if (!cs) return true;
              if (cs.display === 'none' || cs.visibility === 'hidden') return false;
              var op = parseFloat(cs.opacity);
              if (!isNaN(op) && op === 0) return false;
              return true;
            }

            function hasConsentMeta(el) {
              var cur = el;
              for (var depth = 0; cur && cur.nodeType === 1 && depth < 8; depth++, cur = cur.parentElement) {
                var meta = ((cur.id || '') + ' ' +
                  (typeof cur.className === 'string' ? cur.className : '') + ' ' +
                  (cur.getAttribute('aria-label') || '') + ' ' +
                  (cur.getAttribute('data-testid') || '')).toLowerCase();
                if (contextWords.test(meta)) return true;
              }
              return false;
            }

            function hasConsentOverlay(el) {
              var cur = el;
              for (var depth = 0; cur && cur.nodeType === 1 && depth < 12; depth++, cur = cur.parentElement) {
                var role = (cur.getAttribute('role') || '').toLowerCase();
                var overlay = role === 'dialog' || role === 'alertdialog' || cur.getAttribute('aria-modal') === 'true';
                if (!overlay) {
                  try {
                    var cs = window.getComputedStyle(cur);
                    if (cs && (cs.position === 'fixed' || cs.position === 'sticky')) overlay = true;
                  } catch (e) {}
                }
                if (overlay) {
                  var txt = (cur.innerText || '').toLowerCase();
                  if (txt.length > 0 && txt.length < 3000 && contextWords.test(txt)) return true;
                }
              }
              return false;
            }

            function clickKnown() {
              for (var i = 0; i < knownSelectors.length; i++) {
                var nodes = null;
                try { nodes = document.querySelectorAll(knownSelectors[i]); } catch (e) { continue; }
                for (var j = 0; j < nodes.length; j++) {
                  var el = nodes[j];
                  if (!el || el.__glideClicked) continue;
                  if (!isVisible(el)) continue;
                  el.__glideClicked = true;
                  try { el.click(); } catch (e) {}
                  return true;
                }
              }
              return false;
            }

            function clickByText() {
              var nodes = null;
              try {
                nodes = document.querySelectorAll('button, [role="button"], input[type="button"], input[type="submit"], a.btn, a.button, a[class*="accept"], a[id*="accept"]');
              } catch (e) { return false; }
              var limit = Math.min(nodes.length, 800);
              for (var i = 0; i < limit; i++) {
                var el = nodes[i];
                if (!el || el.__glideClicked) continue;
                var raw = (el.innerText || el.value || el.getAttribute('aria-label') || el.getAttribute('title') || '').replace(/\s+/g, ' ').trim();
                if (!raw || raw.length > 40) continue;
                if (!acceptWords.test(raw)) continue;
                if (!isVisible(el)) continue;
                if (!hasConsentMeta(el) && !hasConsentOverlay(el)) continue;
                el.__glideClicked = true;
                try { el.click(); } catch (e) {}
                return true;
              }
              return false;
            }

            function attempt() {
              return clickKnown() || clickByText();
            }

            if (attempt()) return;
            var tries = 0;
            var timer = setInterval(function() {
              tries++;
              if (attempt() || tries >= 16) {
                clearInterval(timer);
              }
            }, 650);
            setTimeout(function() { clearInterval(timer); }, 11000);
          } catch (e) {}
        })();
        """.trimIndent()
}
