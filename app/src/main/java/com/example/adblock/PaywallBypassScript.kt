package com.example.adblock

/**
 * Builds the page script for Bypass Paywalls Clean rules.
 *
 * The bundled BPC content scripts (contentScript.js + the matching cs_local file) provide the
 * site-specific handlers and the generic cs_code/AMP/ld_* logic. A small adapter supplies the
 * browser-extension APIs they expect, plus native fetch/cookie hooks, cookie cleanup, and
 * fetch/XHR header spoofing for the WebView environment.
 */
internal object PaywallBypassScript {
    fun build(
        rule: PaywallDomainRule,
        pageUrl: String?,
        runtime: String,
        bridgeNonce: String? = null,
    ): String {
        val bpc = LinkedHashMap<String, Any?>()
        for ((key, value) in rule.bpcData) {
            if (value != null) bpc[key] = value
        }
        if (rule.csCode != null) bpc["cs_code"] = rule.csCode
        if (rule.clearLocalStorage) bpc["cs_clear_lclstrg"] = 1
        if (!rule.ampRedirect.isNullOrBlank()) bpc["amp_redirect"] = rule.ampRedirect
        if (rule.ampUnhide) bpc["amp_unhide"] = 1

        val headers = rule.headers
        val spoof =
            if (headers != null && headers.hasModifiers) {
                linkedMapOf(
                    "domain" to headers.domain,
                    "ua" to headers.userAgent,
                    "referer" to headers.referer,
                    "headers" to headers.customHeaders,
                    "googlebot" to headers.googlebot,
                    "randomIp" to headers.randomIpMode,
                    "filterSource" to headers.filterSource,
                    "filterFlags" to headers.filterFlags,
                )
            } else {
                null
            }
        val payload =
            linkedMapOf(
                "bpc" to bpc,
                "cookieRemoveAll" to rule.cookiePolicy.removeAll,
                "cookieDrop" to rule.cookiePolicy.dropNames,
                "cookieHold" to rule.cookiePolicy.holdNames,
                "spoof" to spoof,
                "bridgeNonce" to bridgeNonce,
                "pageUrl" to pageUrl,
            )
        val payloadJson = BypassPaywallsJson.write(payload)
        val safeRuntime = runtime.replace("</script", "<\\/script")
        return buildString {
            append("(function(){try{\n")
            append("if(window.__glidePaywallStarted)return;window.__glidePaywallStarted=true;\n")
            append("var __glideCFG=").append(payloadJson).append(";\n")
            append(SHIM)
            append('\n')
            append(safeRuntime)
            append('\n')
            append(FOOTER)
            append("\n}catch(e){}})();")
        }
    }

    private val SHIM =
        """
        var __glideMessageListener = null;
        var __glideFetchSeq = 0;
        var __glidePendingFetch = {};
        var __glideNativeObj = window.__glidePaywallNative || null;
        var __glideNativeReady = !!(__glideNativeObj && __glideCFG.bridgeNonce);
        var __glidePendingExtSrc = [];

        window.__glidePaywallFetchResult = function(nonce, id, status, body) {
          try {
            if (!__glideCFG.bridgeNonce || nonce !== __glideCFG.bridgeNonce) return;
            var cb = __glidePendingFetch[id];
            if (!cb) return;
            delete __glidePendingFetch[id];
            cb(Number(status) || 0, String(body == null ? '' : body));
          } catch (e) {}
        };

        function __glideSendNativeFetch(url, options, callback) {
          var id = ++__glideFetchSeq;
          __glidePendingFetch[id] = callback;
          if (!__glideNativeReady) {
            delete __glidePendingFetch[id];
            callback(0, '');
            return;
          }
          try {
            __glideNativeObj.fetch(
              __glideCFG.bridgeNonce,
              id,
              String(url),
              JSON.stringify(options || {})
            );
          } catch (e) {
            delete __glidePendingFetch[id];
            callback(0, '');
          }
        }

        function __glideGetNested(obj, key) {
          try {
            if (obj && key in obj) return obj[key];
            var keys = String(key).split('.');
            var value = obj;
            for (var i = 0; i < keys.length; i++) {
              value = value[keys[i]];
              if (value == null) break;
            }
            return value;
          } catch (e) {
            return undefined;
          }
        }

        function __glideNativeExtFetch(data) {
          var options = data.options || {};
          var request = {
            method: options.method || 'GET',
            headers: options.headers || {},
            body: options.body || ''
          };
          __glideSendNativeFetch(data.url, request, function(status, body) {
            try {
              var out = {
                url: data.url,
                data_ext_fetch_id: data.data_ext_fetch_id,
                html: ''
              };
              if (status >= 200 && status < 300) {
                if (data.json_key) {
                  try {
                    var json = JSON.parse(body);
                    var nested = __glideGetNested(json, data.json_key);
                    out.html = typeof nested === 'string' ? nested : JSON.stringify(nested);
                  } catch (e) {
                    out.html = '';
                  }
                } else {
                  out.html = body;
                }
              }
              if (__glideMessageListener) {
                __glideMessageListener({msg: 'showExtFetch', data: out}, {});
              }
            } catch (e) {}
          });
        }

        function __glideShowExtSrc(data) {
          try {
            if (__glideMessageListener) {
              __glideMessageListener({msg: 'showExtSrc', data: data}, {});
            }
          } catch (e) {}
        }

        function __glideNativeExtSrc(data) {
          function attempt(src) {
            __glideSendNativeFetch(src, {method: 'GET', headers: data.headers || {}}, function(status, html) {
              try {
                if (status < 200 || status >= 300) {
                  data.html = '';
                  data.blocked = status > 0;
                  __glideShowExtSrc(data);
                  return;
                }
                var url = String(data.url || '');
                if (url.indexOf('https://archive.') === 0 && String(src).indexOf('/https') !== -1) {
                  if (html.indexOf('<div class="TEXT-BLOCK"') !== -1) {
                    var part = html.split('<div class="TEXT-BLOCK"')[1].split('</div>')[0];
                    var nested = part.split('href="')[1].split('"')[0];
                    if (nested) {
                      data.url_src = nested;
                      attempt(nested);
                      return;
                    }
                  } else {
                    html = '';
                  }
                }
                if (html) {
                  if (data.base64) {
                    try {
                      html = decodeURIComponent(escape(atob(html)));
                      data.selector_source = 'body';
                    } catch (e) {}
                  }
                  var parser = new DOMParser();
                  var safe = html
                    .replace(/<script[^>]*>/g, '<!--')
                    .replace(/<\/script>/g, '-->')
                    .replace(/onclick="[^"]+"/g, '');
                  var doc = parser.parseFromString(safe, 'text/html');
                  var article = doc.querySelector(data.selector_source);
                  data.html = article ? article.outerHTML : '';
                } else {
                  data.html = '';
                }
                __glideShowExtSrc(data);
              } catch (e) {
                data.html = '';
                __glideShowExtSrc(data);
              }
            });
          }
          attempt(data.url_src || data.url);
        }

        var __glideExtApi = {
          runtime: {
            getManifest: function() { return {key: 'glide'}; },
            onMessage: {
              addListener: function(fn) { __glideMessageListener = fn; }
            },
            sendMessage: function(message) {
              try {
                if (!message || typeof message !== 'object') return Promise.resolve();
                if (message.request === 'getExtFetch' && message.data) {
                  __glideNativeExtFetch(message.data);
                  return Promise.resolve();
                }
                if (message.request === 'getExtSrc' && message.data) {
                  __glideNativeExtSrc(message.data);
                  return Promise.resolve();
                }
                if (message.request === 'clear_cookies_domain' && message.data) {
                  if (__glideNativeReady) {
                    try {
                      __glideNativeObj.clearCookies(
                        __glideCFG.bridgeNonce,
                        String(message.data.domain || '')
                      );
                    } catch (e) {}
                  }
                }
                if (message.request === 'refreshCurrentTab') {
                  window.setTimeout(function() { window.location.reload(true); }, 500);
                }
              } catch (e) {}
              return Promise.resolve();
            },
            lastError: null
          },
          storage: {
            local: {
              get: function(keys, callback) {
                if (typeof callback === 'function') callback({});
              },
              set: function() {}
            }
          }
        };
        var chrome = __glideExtApi;
        var browser = __glideExtApi;
        var ext_api = __glideExtApi;
        """

    private val FOOTER =
        """
        try {
          function __glideExpireCookie(name) {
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
          }

          function __glideRemoveCookies() {
            try {
              var removeAll = !!__glideCFG.cookieRemoveAll;
              var drop = __glideCFG.cookieDrop || [];
              var hold = __glideCFG.cookieHold || [];
              if (!removeAll && drop.length === 0 && hold.length === 0) return;
              var visible = [];
              var raw = document.cookie ? document.cookie.split(';') : [];
              for (var i = 0; i < raw.length; i++) {
                var name = raw[i].split('=')[0].trim();
                if (name) visible.push(name);
              }
              var candidates = visible.slice();
              for (var d = 0; d < drop.length; d++) {
                if (candidates.indexOf(drop[d]) === -1) candidates.push(drop[d]);
              }
              for (var c = 0; c < candidates.length; c++) {
                var cookieName = candidates[c];
                if (/(consent|^optanon)/i.test(cookieName)) continue;
                var shouldRemove = false;
                if (hold.length) {
                  shouldRemove = hold.indexOf(cookieName) === -1;
                } else if (drop.length) {
                  shouldRemove = drop.indexOf(cookieName) !== -1;
                } else {
                  shouldRemove = removeAll;
                }
                if (shouldRemove) __glideExpireCookie(cookieName);
              }
            } catch (e) {}
          }

          function __glideInstallHeaderSpoof() {
            var spoof = __glideCFG.spoof;
            if (!spoof) return;
            var filterRe = null;
            if (spoof.filterSource) {
              try {
                filterRe = new RegExp(spoof.filterSource, spoof.filterFlags || '');
              } catch (e) {
                filterRe = null;
              }
            }
            function hostOf(url) {
              try {
                return new URL(url, window.location.href).hostname.toLowerCase();
              } catch (e) {
                return '';
              }
            }
            function matches(url) {
              try {
                if (filterRe) return filterRe.test(String(url));
                var h = hostOf(String(url));
                if (!h || !spoof.domain) return false;
                var d = String(spoof.domain).toLowerCase();
                return h === d || h.endsWith('.' + d);
              } catch (e) {
                return false;
              }
            }
            function randomInt(max) {
              return Math.floor(Math.random() * max);
            }
            function randomIp(mode) {
              var first;
              if (mode === 'eu') first = 185;
              else if (mode === 'private_lan') first = 10;
              else first = randomInt(224);
              var parts = [String(first)];
              for (var i = 0; i < 3; i++) parts.push(String(randomInt(255) + 1));
              return parts.join('.');
            }
            function extraHeadersFor(url) {
              var out = {};
              if (spoof.referer) out['Referer'] = String(spoof.referer);
              if (spoof.headers) {
                for (var k in spoof.headers) out[k] = String(spoof.headers[k]);
              }
              if (spoof.googlebot) out['X-Forwarded-For'] = '66.249.66.1';
              else if (spoof.randomIp) out['X-Forwarded-For'] = randomIp(spoof.randomIp);
              return out;
            }
            try {
              var origFetch = window.fetch;
              if (typeof origFetch === 'function') {
                window.fetch = function(input, init) {
                  try {
                    var url = typeof input === 'string' ? input : (input && input.url) || '';
                    if (matches(url)) {
                      init = init ? Object.assign({}, init) : {};
                      var headers = {};
                      if (init.headers) {
                        try {
                          new Headers(init.headers).forEach(function(value, key) {
                            headers[key] = value;
                          });
                        } catch (e) {
                          for (var key in init.headers) headers[key] = init.headers[key];
                        }
                      }
                      var extra = extraHeadersFor(url);
                      for (var name in extra) headers[name] = extra[name];
                      init.headers = headers;
                    }
                  } catch (e) {}
                  return origFetch.call(this || window, input, init);
                };
              }
            } catch (e) {}
            try {
              var XHR = window.XMLHttpRequest;
              if (XHR && XHR.prototype) {
                var origOpen = XHR.prototype.open;
                var origSend = XHR.prototype.send;
                XHR.prototype.open = function(method, url) {
                  try {
                    this.__glideSpoofUrl = String(url);
                    this.__glideDoHeaderSpoof = matches(url);
                  } catch (e) {}
                  return origOpen.apply(this, arguments);
                };
                XHR.prototype.send = function() {
                  try {
                    if (this.__glideDoHeaderSpoof) {
                      var extra = extraHeadersFor(this.__glideSpoofUrl);
                      for (var name in extra) {
                        try { this.setRequestHeader(name, extra[name]); } catch (e) {}
                      }
                    }
                  } catch (e) {}
                  return origSend.apply(this, arguments);
                };
              }
            } catch (e) {}
          }

          __glideInstallHeaderSpoof();
        } catch (e) {}

        if (__glideMessageListener) {
          try {
            __glideMessageListener({msg: 'bg2cs', data: __glideCFG.bpc}, {});
          } catch (e) {}
        }

        __glideRemoveCookies();
        var __glideDelays = [250, 700, 1200, 2000, 3200];
        for (var __glideT = 0; __glideT < __glideDelays.length; __glideT++) {
          (function(delay) {
            window.setTimeout(__glideRemoveCookies, delay);
          })(__glideDelays[__glideT]);
        }
        """
}
