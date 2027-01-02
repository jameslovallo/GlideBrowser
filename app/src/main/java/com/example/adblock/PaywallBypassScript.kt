package com.example.adblock

/**
 * Page-side part of Bypass Paywalls Clean rule handling: applies `cs_code` DOM directives, clears
 * metering storage, removes listed cookies, and handles AMP unhide/redirect rules.
 *
 * It mirrors the relevant helpers in BPC's contentScript.js but runs as one small injected
 * script, retries briefly after load, and guards against redirect loops.
 */
internal object PaywallBypassScript {
    fun build(rule: PaywallDomainRule): String {
        val payload =
            BypassPaywallsJson.write(
                linkedMapOf(
                    "cs" to rule.csCode,
                    "clearStorage" to rule.clearLocalStorage,
                    "cookieRemoveAll" to rule.cookiePolicy.removeAll,
                    "cookieDrop" to rule.cookiePolicy.dropNames,
                    "cookieHold" to rule.cookiePolicy.holdNames,
                    "ampRedirect" to rule.ampRedirect,
                    "ampUnhide" to rule.ampUnhide,
                )
            )
        return SCRIPT.replace("__GLIDE_PAYLOAD__", payload)
    }

    private val SCRIPT =
        """
        (function() {
          try {
            if (window.__glidePaywallStarted) return;
            window.__glidePaywallStarted = true;
            var CFG = __GLIDE_PAYLOAD__;
            var cs = CFG.cs;
            var clearStorage = !!CFG.clearStorage;
            var cookieRemoveAll = !!CFG.cookieRemoveAll;
            var cookieDrop = CFG.cookieDrop || [];
            var cookieHold = CFG.cookieHold || [];
            var ampRedirect = CFG.ampRedirect || '';
            var ampUnhide = !!CFG.ampUnhide;
            var hideStyleId = 'glide-paywall-hide';
            var addStyleId = 'glide-paywall-add';
            var waiting = {};

            function addRuleStyle(id, css) {
              try {
                if (!document.head || !css) return;
                var style = document.getElementById(id);
                if (!style) {
                  style = document.createElement('style');
                  style.id = id;
                  document.head.appendChild(style);
                }
                if (style.textContent.indexOf(css) === -1) style.textContent += css;
              } catch (e) {}
            }

            function hideSelector(selector) {
              try {
                if (!selector) return;
                addRuleStyle(hideStyleId, selector + '{display:none!important;}');
              } catch (e) {}
            }

            function removeNode(node) {
              try {
                if (node && node.parentNode) node.parentNode.removeChild(node);
              } catch (e) {}
            }

            function waitRemove(selector) {
              try {
                if (!selector || waiting[selector]) return;
                waiting[selector] = true;
                var attempt = function() {
                  var nodes = document.querySelectorAll(selector);
                  for (var i = 0; i < nodes.length; i++) removeNode(nodes[i]);
                  return nodes.length > 0;
                };
                attempt();
                var tries = 0;
                var timer = setInterval(function() {
                  tries++;
                  attempt();
                  if (tries >= 20) clearInterval(timer);
                }, 500);
              } catch (e) {}
            }

            function applyCs(elems) {
              if (!elems) return;
              if (!Array.isArray(elems)) elems = [elems];
              for (var i = 0; i < elems.length; i++) {
                var elem = elems[i];
                if (!elem || typeof elem !== 'object') continue;
                try {
                  if (elem.add_style) {
                    addRuleStyle(addStyleId, String(elem.add_style));
                  } else if (elem.hide_elem) {
                    hideSelector(String(elem.hide_elem));
                  } else if (elem.rm_elem_wait) {
                    waitRemove(String(elem.rm_elem_wait));
                  } else if (elem.cond) {
                    var first = true;
                    var items = document.querySelectorAll(elem.cond);
                    for (var j = 0; j < items.length; j++) {
                      var item = items[j];
                      if (elem.rm_elem) removeNode(item);
                      if (elem.rm_class) {
                        var classes = String(elem.rm_class).split(/[,|]/);
                        for (var k = 0; k < classes.length; k++) {
                          var cls = classes[k].trim();
                          if (cls) item.classList.remove(cls);
                        }
                      }
                      if (elem.rm_attrib) {
                        var attribs = String(elem.rm_attrib).split('|');
                        for (var a = 0; a < attribs.length; a++) {
                          var attr = attribs[a].trim();
                          if (attr) item.removeAttribute(attr);
                        }
                      }
                      if (elem.set_attrib && String(elem.set_attrib).indexOf('|') !== -1) {
                        var parts = String(elem.set_attrib).split('|');
                        item.setAttribute(parts[0], parts.slice(1).join('|'));
                      }
                      if (first && elem.elems) {
                        first = false;
                        applyCs(elem.elems);
                      }
                    }
                  } else if (elem.elems) {
                    applyCs(elem.elems);
                  }
                } catch (e) {}
              }
            }

            function clearSiteStorage() {
              try {
                if (clearStorage) {
                  window.localStorage.clear();
                  window.sessionStorage.clear();
                }
              } catch (e) {}
            }

            function expireCookie(name) {
              try {
                if (!name) return;
                var expires = 'expires=Thu, 01 Jan 1970 00:00:00 GMT';
                var host = window.location.hostname;
                var base = host.replace(/^www\./, '');
                var domains = ['', '; domain=' + host, '; domain=.' + host];
                if (base && base !== host) domains.push('; domain=.' + base);
                var paths = ['/'];
                var path = window.location.pathname;
                if (path && path !== '/') paths.push(path);
                for (var i = 0; i < paths.length; i++) {
                  for (var j = 0; j < domains.length; j++) {
                    document.cookie = name + '=; ' + expires + '; path=' + paths[i] + domains[j];
                  }
                }
              } catch (e) {}
            }

            function removeCookies() {
              try {
                if (!cookieRemoveAll && cookieDrop.length === 0 && cookieHold.length === 0) return;
                var visible = [];
                var raw = document.cookie ? document.cookie.split(';') : [];
                for (var i = 0; i < raw.length; i++) {
                  var name = raw[i].split('=')[0].trim();
                  if (name) visible.push(name);
                }
                var candidates = visible.slice();
                if (cookieDrop && cookieDrop.length) {
                  for (var d = 0; d < cookieDrop.length; d++) {
                    if (candidates.indexOf(cookieDrop[d]) === -1) candidates.push(cookieDrop[d]);
                  }
                }
                for (var c = 0; c < candidates.length; c++) {
                  var cookieName = candidates[c];
                  if (/(consent|^optanon)/i.test(cookieName)) continue;
                  var shouldRemove = false;
                  if (cookieHold && cookieHold.length) {
                    shouldRemove = cookieHold.indexOf(cookieName) === -1;
                  } else if (cookieDrop && cookieDrop.length) {
                    shouldRemove = cookieDrop.indexOf(cookieName) !== -1;
                  } else {
                    shouldRemove = cookieRemoveAll;
                  }
                  if (shouldRemove) expireCookie(cookieName);
                }
              } catch (e) {}
            }

            function ampUnhideContent() {
              try {
                if (!document.querySelector('script[src*="/amp-access-"], script[src*="/amp-subscriptions-"]')) return;
                var previews = document.querySelectorAll('[subscriptions-section="content-not-granted"]');
                for (var i = 0; i < previews.length; i++) removeNode(previews[i]);
                var sections = document.querySelectorAll('[subscriptions-section="content"]');
                for (var j = 0; j < sections.length; j++) sections[j].removeAttribute('subscriptions-section');
                var hidden = document.querySelectorAll('[amp-access][amp-access-hide]:not([amp-access="error"]):not([amp-access^="message"]):not(.piano)');
                for (var k = 0; k < hidden.length; k++) hidden[k].removeAttribute('amp-access-hide');
              } catch (e) {}
            }

            function redirectToAmp() {
              try {
                if (!ampRedirect) return;
                var ampScript = document.querySelector('script[src^="https://cdn.ampproject.org/"]');
                var ampLink = document.querySelector('head > link[rel="amphtml"]');
                if (ampScript && !ampLink) return;
                var parts = ampRedirect.split('|');
                var paywallSelector = parts[0];
                var ampUrl = parts.length > 1 ? parts[1] : '';
                if (ampUrl.indexOf('{path}') !== -1) {
                  ampUrl = ampUrl.replace('{path}', window.location.pathname).replace(/\/\//g, '/');
                }
                if (ampUrl.indexOf('{host}') !== -1) {
                  ampUrl = 'https://' + ampUrl.replace('{host}', window.location.hostname.replace(/^www\./, ''));
                }
                if (!paywallSelector || !document.querySelector(paywallSelector)) return;
                var target = ampLink && ampLink.href ? ampLink.href : (ampUrl || '');
                if (!target) return;
                if (target.split(/[#?]/)[0] === window.location.href.split(/[#?]/)[0]) return;
                var last = 0;
                try { last = Number(window.sessionStorage.getItem('###_glide_amp_loop')) || 0; } catch (e) {}
                if (last && Date.now() - last < 2000) return;
                try { window.sessionStorage.setItem('###_glide_amp_loop', String(Date.now())); } catch (e) {}
                window.location.href = target;
              } catch (e) {}
            }

            function applyAll() {
              applyCs(cs);
              if (ampUnhide) ampUnhideContent();
            }

            applyAll();
            clearSiteStorage();
            removeCookies();

            var delays = [250, 700, 1200, 2000, 3200];
            for (var t = 0; t < delays.length; t++) {
              (function(delay) {
                window.setTimeout(function() {
                  applyAll();
                  clearSiteStorage();
                  removeCookies();
                }, delay);
              })(delays[t]);
            }
            if (ampRedirect) window.setTimeout(redirectToAmp, 900);
          } catch (e) {}
        })();
        """.trimIndent()
}
