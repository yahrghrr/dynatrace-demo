// Tells Dynatrace RUM who is signed in. OneAgent adds the RUM JavaScript to the page by itself.
(function () {
  'use strict';
  var user = document.body.dataset.user;
  var status = document.getElementById('rum');
  var RETRY_MS = 250;
  var MAX_TRIES = 40; // 10 seconds

  var sent = {};

  // Sends the user ID once through each API that is there
  function identify(api) {
    if (!window[api] || typeof window[api].identifyUser !== 'function') return false;
    if (user && !sent[api]) window[api].identifyUser(user);
    sent[api] = true;
    return true;
  }

  function check(triesLeft) {
    // "dynatrace" is the current RUM API and "dtrum" the RUM Classic one. A page can have both.
    var classic = identify('dtrum');
    var current = identify('dynatrace');
    if (!(classic && current) && triesLeft > 0) setTimeout(check, RETRY_MS, triesLeft - 1);

    if (current) status.textContent = 'Dynatrace RUM: active';
    else if (classic) status.textContent = 'Dynatrace RUM: Classic only';
    else if (triesLeft === 0) status.textContent = 'Dynatrace RUM: not found on this page';
    if (user && (current || classic)) status.textContent += ', user ID "' + user + '" sent';
  }
  check(MAX_TRIES);

  // A RUM session keeps one user ID, so end it here. The next person on this browser gets their own.
  var logout = document.getElementById('logout');
  if (logout) {
    logout.addEventListener('submit', function () {
      if (window.dtrum && typeof window.dtrum.endSession === 'function') window.dtrum.endSession();
    });
  }
})();
