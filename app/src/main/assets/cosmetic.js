(function () {
  if (window.__tdc) return;
  window.__tdc = 1;

  // 1) Ẩn phần tử quảng cáo bằng CSS (nhẹ, áp dụng cho cả phần tử xuất hiện sau)
  var SEL = [
    'ins.adsbygoogle', '.adsbygoogle', '[id^="google_ads"]', '[id*="google_ads_iframe"]',
    'iframe[src*="doubleclick"]', 'iframe[src*="googlesyndication"]', 'iframe[src*="/ads/"]',
    'iframe[src*="adsterra"]', 'iframe[src*="exoclick"]', 'iframe[src*="propeller"]',
    'iframe[id^="aswift"]', 'iframe[name^="aswift"]',
    'a[href*="doubleclick.net"]', 'a[href*="googleadservices"]', 'a[href*="/ads/click"]',
    '[class~="ads"]', '[class~="ad"]', '[class~="advert"]', '[class~="adverts"]',
    '[class~="advertisement"]', '[class~="ad-banner"]', '[class~="ads-banner"]',
    '[class~="banner-ads"]', '[class~="banner-ad"]', '[class~="box-ads"]', '[class~="adv-box"]',
    '[class~="ads-box"]', '[class~="ads_pc"]', '[class~="ads_mobile"]', '[class~="ads-pc"]',
    '[class~="ads-mobile"]', '[class~="popup-ads"]', '[class~="pop-banner"]',
    '[class~="floating-ads"]', '[class~="ads-floating"]', '[class~="ads-fixed"]',
    '[class*="adsbox"]', '[class*="catfish"]', '[class*="quang-cao"]', '[class*="quangcao"]',
    '[class*="ads-container"]', '[class*="ad-container"]', '[class*="ad-wrapper"]',
    '[class*="ads-wrapper"]', '[class*="ad-slot"]', '[class*="ads-slot"]',
    '[id~="ads"]', '[id^="ads-"]', '[id^="ads_"]', '[id^="ad-"]', '[id^="ad_"]',
    '[id^="div-gpt-ad"]', '[id*="catfish"]', '[id*="banner-ad"]', '[id*="banner_ad"]',
    '[id*="quangcao"]', '[id*="popup-ads"]', '[id*="pc_ads"]', '[id*="mobile_ads"]',
    '[data-ad]', '[data-ad-slot]', '[data-ad-client]', '[data-google-query-id]',
    'div[id^="ADS"]', 'div[id^="Ads"]', '.sponsored', '.sponsor-banner', '.ad-placeholder'
  ].join(',');

  function addStyle() {
    var root = document.head || document.documentElement;
    if (!root) return false;
    var st = document.createElement('style');
    st.textContent = SEL + '{display:none!important;visibility:hidden!important;' +
      'height:0!important;min-height:0!important;pointer-events:none!important}';
    root.appendChild(st);
    return true;
  }
  if (!addStyle()) document.addEventListener('DOMContentLoaded', addStyle);

  // 2) Gỡ lớp phủ vô hình phủ kín màn hình (chạm đâu cũng bật popup)
  function isFull() {
    return document.fullscreenElement || document.webkitFullscreenElement;
  }
  function overlay(el) {
    var cs;
    try { cs = getComputedStyle(el); } catch (e) { return false; }
    if (cs.position !== 'fixed' && cs.position !== 'absolute') return false;
    if (cs.display === 'none' || cs.visibility === 'hidden') return false;
    var z = parseInt(cs.zIndex, 10);
    if (isNaN(z) || z < 1000) return false;
    var r = el.getBoundingClientRect();
    var vw = window.innerWidth, vh = window.innerHeight;
    if (r.width * r.height < vw * vh * 0.6) return false;
    // Không đụng vào thứ có nội dung thật: video, ô nhập, nút, chữ dài
    if (el.querySelector('video,input,textarea,select,button,canvas,form')) return false;
    if ((el.innerText || '').trim().length > 20) return false;
    // Chỉ gỡ nếu là liên kết hoặc chứa iframe/liên kết (đặc điểm của lớp quảng cáo)
    return el.tagName === 'A' || !!el.querySelector('iframe,a');
  }
  function sweep() {
    if (isFull() || !document.body) return;
    var kids = document.body.children;
    for (var i = kids.length - 1; i >= 0; i--) {
      var el = kids[i];
      if (el.tagName === 'SCRIPT' || el.tagName === 'STYLE') continue;
      if (overlay(el)) { try { el.remove(); } catch (e) {} }
    }
    // Quảng cáo hay khóa cuộn trang: mở lại nếu body bị khóa mà không có hộp thoại thật
    var b = document.body;
    if (b.style && b.style.overflow === 'hidden' && !document.querySelector('dialog[open]')) {
      b.style.overflow = '';
    }
  }

  var pending = 0;
  function later() {
    if (pending) return;
    pending = setTimeout(function () { pending = 0; sweep(); }, 400);
  }
  function start() {
    sweep();
    if (!document.body) return;
    try {
      // Chỉ theo dõi con trực tiếp của body: đủ cho lớp phủ, ít tốn pin
      new MutationObserver(later).observe(document.body, { childList: true });
    } catch (e) {}
    setTimeout(sweep, 1500);
    setTimeout(sweep, 4000);
    setTimeout(sweep, 9000);
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start);
  else start();
})();
