/* Pont entre l'app et la page : window.ecran, l'événement « ecran » et les variables CSS. */
(function () {
  var ecran = window.ecran = {};
  function css(nom, valeur) { document.documentElement.style.setProperty('--' + nom, valeur); }
  function appliquer(etat) {
    Object.keys(etat).forEach(function (k) { ecran[k] = etat[k]; });
    var o = etat.options || {}, m = etat.marges || {};
    Object.keys(o).forEach(function (k) { css(k, typeof o[k] === 'boolean' ? (o[k] ? 1 : 0) : o[k]); });
    Object.keys(m).forEach(function (k) { css('marge-' + k, m[k] + 'px'); });
    if (etat.batterie) css('batterie', etat.batterie.niveau);
    document.documentElement.style.filter = etat.filtre || '';
  }
  window.__ecranMaj = function (etat) {
    appliquer(etat);
    window.dispatchEvent(new CustomEvent('ecran', { detail: ecran }));
  };
  appliquer(window.__ecranDepart || {});

  /* Limite d'images par seconde. */
  var max = window.__ecranImages || 60;
  if (max < 60) {
    var natif = window.requestAnimationFrame.bind(window), file = new Map(), suivant = 1, dernier = 0, attend = false;
    var pas = 1000 / max - 4;
    function tour(t) {
      attend = false;
      if (t - dernier >= pas) {
        dernier = t;
        var lot = file; file = new Map();
        lot.forEach(function (f) { try { f(t); } catch (e) { setTimeout(function () { throw e; }); } });
      }
      if (file.size && !attend) { attend = true; natif(tour); }
    }
    window.requestAnimationFrame = function (f) {
      var id = suivant++; file.set(id, f);
      if (!attend) { attend = true; natif(tour); }
      return id;
    };
    window.cancelAnimationFrame = function (id) { file.delete(id); };
  }

  /* Sans Internet, les connexions directes entre appareils sont retirées aussi. */
  if (window.__ecranHorsLigne) ['RTCPeerConnection', 'webkitRTCPeerConnection', 'WebTransport'].forEach(function (n) {
    try { Object.defineProperty(window, n, { value: undefined }); } catch (e) {}
  });

  /* Son coupé, sauf si l'option est activée. */
  if (window.__ecranMuet && window.HTMLMediaElement) {
    var lire = HTMLMediaElement.prototype.play;
    HTMLMediaElement.prototype.play = function () { this.muted = true; return lire.apply(this, arguments); };
    document.addEventListener('play', function (e) { e.target.muted = true; }, true);
  }

  var base = document.createElement('style');
  base.textContent = 'html,body{margin:0;-webkit-tap-highlight-color:transparent;-webkit-user-select:none;user-select:none}';
  (document.head || document.documentElement).appendChild(base);
})();
