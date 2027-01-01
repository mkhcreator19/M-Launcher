(() => {
  const LANG_KEY = "mlauncher_lang";
  const THEME_KEY = "mlauncher_theme";
  let currentLang = localStorage.getItem(LANG_KEY) === "en" ? "en" : "vi";
  let currentTheme = localStorage.getItem(THEME_KEY) === "light" ? "light" : "dark";
  let benchMode = "background";
  let installTab = "android";
  let liquidGlassOn = true;

  const DATA = {
    bench: {
      background: {
        vivoPillVi: "Nhẹ hơn 4.99×",
        vivoPillEn: "4.99× lighter",
        vivoStock: "487.5 MB",
        vivoStockW: "92%",
        vivoMl: "97.7 MB (−80.0%)",
        vivoMlW: "18.5%",
        tecnoPillVi: "Nhẹ hơn 2.17×",
        tecnoPillEn: "2.17× lighter",
        tecnoStock: "160.7 MB",
        tecnoStockW: "30.4%",
        tecnoMl: "74.0 MB (−53.9%)",
        tecnoMlW: "14%"
      },
      active: {
        vivoPillVi: "Nhẹ hơn 3.61×",
        vivoPillEn: "3.61× lighter",
        vivoStock: "529.1 MB",
        vivoStockW: "100%",
        vivoMl: "146.4 MB (−72.3%)",
        vivoMlW: "27.7%",
        tecnoPillVi: "Nhẹ hơn 2.55×",
        tecnoPillEn: "2.55× lighter",
        tecnoStock: "203.0 MB",
        tecnoStockW: "38.4%",
        tecnoMl: "79.5 MB (−60.8%)",
        tecnoMlW: "15%"
      }
    },
    install: {
      android: {
        vi: [
          "Tải file M-Launcher-v1.0.0.apk (725 KB, chữ ký v2/v3, arm64-v8a) từ GitHub Releases.",
          "Đặt M Launcher làm ứng dụng Màn hình chính mặc định trong Cài đặt Android.",
          "Mở Cài đặt M Launcher để bật Liquid Glass, chỉnh độ trong suốt, kích thước đồng hồ và bộ icon M Linear Gradient v9."
        ],
        en: [
          "Download M-Launcher-v1.0.0.apk (725 KB, v2/v3 signed, arm64-v8a) from GitHub Releases.",
          "Set M Launcher as your default Home app in Android Settings.",
          "Open M Launcher Settings to tune Liquid Glass, transparency, clock size, and M Linear Gradient v9 icons."
        ]
      },
      vivo: {
        vi: [
          "Cài M-Launcher-v1.0.0.apk, bật 'Cài đặt qua USB' nếu cài qua ADB và xác nhận quyền trên OriginOS.",
          "Vào Cài đặt M Launcher → Tần số quét màn hình → chọn 120 Hz hoặc 144 Hz để mở khoá độ mượt tối đa.",
          "Để hết chớp đen nền khi mở khoá vân tay: chọn Giao diện & Chủ đề → Ảnh nền chống chớp đen (Vivo / OriginOS) qua Photo Picker."
        ],
        en: [
          "Install M-Launcher-v1.0.0.apk and confirm permissions on OriginOS (enable 'Install via USB' if using ADB).",
          "In M Launcher Settings → Max Refresh Rate → choose 120 Hz or 144 Hz instead of System Default.",
          "For instant fingerprint unlock wallpaper: Look & Themes → Anti-Black Wallpaper (Vivo / OriginOS) via Photo Picker."
        ]
      },
      tecno: {
        vi: [
          "Cài M-Launcher-v1.0.0.apk và chọn M Launcher làm màn hình chính mặc định trên HiOS.",
          "Bật quyền Truy cập thông báo để sử dụng thẻ kính mờ xem nhanh, trả lời và vuốt ngang xoá.",
          "Vuốt phải trên từng app để mở App Shortcuts có icon thật hoặc gạt Dùng icon gốc nếu muốn giữ icon hệ thống."
        ],
        en: [
          "Install M-Launcher-v1.0.0.apk and set M Launcher as your default Home app on HiOS.",
          "Enable Notification Access for frosted quick-view cards, inline reply, and swipe-to-dismiss.",
          "Swipe right on any app for real-icon App Shortcuts or toggle Use original icon per app."
        ]
      }
    },
    faq: [
      {
        q_vi: "Tại sao M Launcher chỉ nặng 725 KB mà vẫn có đủ Liquid Glass & 144 Hz?",
        q_en: "How is M Launcher only 725 KB while packing Liquid Glass & 144 Hz?",
        a_vi: "Toàn bộ bố cục, vật lý cuộn, cử chỉ và tìm kiếm viết bằng Rust native (572 KB libmlauncher.so, căn trang ELF 16 KB). Lớp giao diện Android mỏng không dùng Gradle hay thư viện nặng, còn Liquid Glass dùng shader quang học cache sẵn (0 cấp phát mỗi frame).",
        a_en: "Layout, scroll physics, gestures, and search run natively in Rust (572 KB libmlauncher.so, 16 KB ELF aligned). Zero Gradle bloat and cached optical Liquid Glass shaders keep per-frame allocations at zero."
      },
      {
        q_vi: "Thanh trượt Độ trong suốt & Liquid Glass hoạt động trên Android nào?",
        q_en: "Which Android versions support Liquid Glass & transparency?",
        a_vi: "Hiệu ứng kính lỏng (viền Fresnel, vệt sáng caustic và thanh trượt 0%–75%) chạy mượt trên mọi máy từ Android 8.0 đến 17. Từ Android 12+ sẽ tự động kết hợp làm mờ nền phần cứng thời gian thực (FLAG_BLUR_BEHIND) hoặc RenderEffect dự phòng.",
        a_en: "Liquid Glass optical shading and the 0%–75% transparency slider run on Android 8.0–17. Android 12+ automatically adds real-time hardware blur (FLAG_BLUR_BEHIND) or RenderEffect fallback."
      },
      {
        q_vi: "App nào mình muốn giữ icon gốc của hệ thống thì làm sao?",
        q_en: "Can I keep the original system icon for specific apps?",
        a_vi: "Có. Vuốt phải trên ứng dụng bất kỳ để mở App Popup thu gọn, sau đó bật nút gạt 'Dùng icon gốc' — chỉ duy nhất app đó đổi về icon hệ thống ngay lập tức.",
        a_en: "Yes. Swipe right on any app to open its compact App Popup and toggle 'Use original icon' — only that app reverts immediately."
      },
      {
        q_vi: "Sao lưu & Khôi phục tệp .json có cần quyền bộ nhớ không?",
        q_en: "Does .json backup export/import require storage permission?",
        a_vi: "Không. Tính năng sử dụng Android Storage Access Framework (SAF) nên bạn lưu/mở tệp .json ở bất kỳ thư mục hoặc Drive nào với 0 quyền bộ nhớ.",
        a_en: "No. It uses Android's Storage Access Framework (SAF) so you can export/import .json files anywhere with zero storage permission."
      },
      {
        q_vi: "Quyền Truy cập thông báo & Trợ năng có an toàn không?",
        q_en: "Are Notification Access and Accessibility safe?",
        a_vi: "Cả hai đều hoàn toàn tuỳ chọn. Thông báo chỉ xử lý cục bộ trong RAM; Trợ năng chỉ phục vụ cử chỉ Khoá màn hình nhanh và không bao giờ đọc nội dung màn hình.",
        a_en: "Both are strictly optional. Notifications remain solely in local RAM; Accessibility only triggers Quick Lock and never reads screen content."
      }
    ]
  };

  const applyTheme = (t) => {
    currentTheme = t === "light" ? "light" : "dark";
    document.documentElement.setAttribute("data-theme", currentTheme);
    localStorage.setItem(THEME_KEY, currentTheme);
    const sun = document.getElementById("theme-icon-sun");
    const moon = document.getElementById("theme-icon-moon");
    if (sun && moon) {
      sun.style.display = currentTheme === "dark" ? "block" : "none";
      moon.style.display = currentTheme === "light" ? "block" : "none";
    }
  };

  const applyLang = (lang) => {
    currentLang = lang === "en" ? "en" : "vi";
    localStorage.setItem(LANG_KEY, currentLang);
    document.documentElement.lang = currentLang;
    document.querySelectorAll(".lang-btn").forEach((b) => {
      b.classList.toggle("active", b.dataset.lang === currentLang);
    });
    document.querySelectorAll("[data-vi][data-en]").forEach((el) => {
      el.innerHTML = currentLang === "en" ? el.dataset.en : el.dataset.vi;
    });
    renderBench();
    renderInstall();
    renderFaq();
  };

  const renderBench = () => {
    const m = DATA.bench[benchMode];
    const set = (id, val) => { const el = document.getElementById(id); if (el) el.textContent = val; };
    const setW = (id, w) => { const el = document.getElementById(id); if (el) el.style.width = w; };
    set("vivo-pill", currentLang === "en" ? m.vivoPillEn : m.vivoPillVi);
    set("vivo-stock-val", m.vivoStock);
    set("vivo-ml-val", m.vivoMl);
    setW("vivo-stock-bar", m.vivoStockW);
    setW("vivo-ml-bar", m.vivoMlW);
    set("tecno-pill", currentLang === "en" ? m.tecnoPillEn : m.tecnoPillVi);
    set("tecno-stock-val", m.tecnoStock);
    set("tecno-ml-val", m.tecnoMl);
    setW("tecno-stock-bar", m.tecnoStockW);
    setW("tecno-ml-bar", m.tecnoMlW);
  };

  const renderInstall = () => {
    const wrap = document.getElementById("install-steps");
    if (!wrap) return;
    const steps = DATA.install[installTab][currentLang];
    wrap.innerHTML = steps
      .map((txt, i) => `<div class="step-box"><div class="step-num">${i + 1}</div><p>${txt}</p></div>`)
      .join("");
  };

  const renderFaq = () => {
    const wrap = document.getElementById("faq-list");
    if (!wrap) return;
    wrap.innerHTML = DATA.faq
      .map(
        (f, i) => `
      <div class="faq-item glass-card${i === 0 ? " open" : ""}">
        <button type="button" class="faq-q">
          <span>${currentLang === "en" ? f.q_en : f.q_vi}</span>
          <span>+</span>
        </button>
        <div class="faq-a">${currentLang === "en" ? f.a_en : f.a_vi}</div>
      </div>`
      )
      .join("");
    wrap.querySelectorAll(".faq-q").forEach((btn) => {
      btn.addEventListener("click", () => {
        btn.parentElement.classList.toggle("open");
      });
    });
  };

  // Init theme & language
  applyTheme(currentTheme);
  applyLang(currentLang);

  document.querySelectorAll(".lang-btn").forEach((btn) => {
    btn.addEventListener("click", () => applyLang(btn.dataset.lang));
  });
  const themeBtn = document.getElementById("theme-toggle");
  if (themeBtn) {
    themeBtn.addEventListener("click", () => applyTheme(currentTheme === "dark" ? "light" : "dark"));
  }

  // Benchmarks toggle
  document.querySelectorAll("[data-bench]").forEach((btn) => {
    btn.addEventListener("click", () => {
      benchMode = btn.dataset.bench;
      document.querySelectorAll("[data-bench]").forEach((b) => b.classList.toggle("active", b === btn));
      renderBench();
    });
  });

  // Install tabs
  document.querySelectorAll("[data-install]").forEach((btn) => {
    btn.addEventListener("click", () => {
      installTab = btn.dataset.install;
      document.querySelectorAll("[data-install]").forEach((b) => b.classList.toggle("active", b === btn));
      renderInstall();
    });
  });

  // Copy SHA-256
  const copyBtn = document.getElementById("copy-sha");
  if (copyBtn) {
    copyBtn.addEventListener("click", async () => {
      const sha = document.getElementById("sha-value")?.textContent.trim();
      if (!sha) return;
      try {
        await navigator.clipboard.writeText(sha);
        const orig = copyBtn.textContent;
        copyBtn.textContent = currentLang === "en" ? "Copied!" : "Đã chép!";
        setTimeout(() => { copyBtn.textContent = orig; }, 1600);
      } catch (_) {}
    });
  }

  // Screenshot Lightbox
  const lightbox = document.getElementById("lightbox");
  const lightboxImg = document.getElementById("lightbox-img");
  const closeLightbox = () => lightbox && lightbox.classList.remove("open");
  document.querySelectorAll(".screen-card[data-full]").forEach((card) => {
    card.addEventListener("click", () => {
      if (!lightbox || !lightboxImg) return;
      lightboxImg.src = card.dataset.full;
      lightbox.classList.add("open");
    });
  });
  document.getElementById("lightbox-close")?.addEventListener("click", closeLightbox);
  lightbox?.addEventListener("click", (e) => { if (e.target === lightbox) closeLightbox(); });
  document.addEventListener("keydown", (e) => { if (e.key === "Escape") closeLightbox(); });

  // Interactive Playground Wiring
  const simScreen = document.getElementById("sim-screen");
  const showSimToast = (msg) => {
    const t = document.getElementById("sim-toast");
    if (!t) return;
    t.textContent = msg;
    t.classList.add("show");
    clearTimeout(t._timer);
    t._timer = setTimeout(() => t.classList.remove("show"), 1600);
  };

  document.querySelectorAll("[data-sim-mode]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const m = btn.dataset.simMode;
      document.querySelectorAll("[data-sim-mode]").forEach((b) => b.classList.toggle("active", b === btn));
      document.getElementById("sim-overlay-search")?.classList.toggle("show", m === "search");
      document.getElementById("sim-overlay-popup")?.classList.toggle("show", m === "popup");
    });
  });
  document.getElementById("sim-overlay-search")?.addEventListener("click", (e) => {
    if (e.target.id === "sim-overlay-search") document.querySelector('[data-sim-mode="home"]')?.click();
  });
  document.getElementById("sim-overlay-popup")?.addEventListener("click", (e) => {
    if (e.target.id === "sim-overlay-popup") document.querySelector('[data-sim-mode="home"]')?.click();
  });

  // Live Liquid Glass toggle
  const liquidBtn = document.getElementById("ctrl-liquid");
  liquidBtn?.addEventListener("click", () => {
    liquidGlassOn = !liquidGlassOn;
    liquidBtn.classList.toggle("on", liquidGlassOn);
    document.querySelectorAll(".sim-glass-card").forEach((c) => c.classList.toggle("liquid-on", liquidGlassOn));
    showSimToast(liquidGlassOn ? "Liquid Glass: BẬT" : "Liquid Glass: TẮT");
  });

  // Live Dialog Transparency slider
  const transSlider = document.getElementById("ctrl-trans");
  const transVal = document.getElementById("ctrl-trans-val");
  transSlider?.addEventListener("input", () => {
    const pct = Number(transSlider.value);
    if (transVal) transVal.textContent = `${pct}%`;
    const op = Math.max(0.25, 1 - pct / 100).toFixed(2);
    simScreen?.style.setProperty("--sim-opacity", op);
  });

  // Live Clock Size slider
  const clockSlider = document.getElementById("ctrl-clock");
  const clockVal = document.getElementById("ctrl-clock-val");
  clockSlider?.addEventListener("input", () => {
    const pct = Number(clockSlider.value);
    if (clockVal) clockVal.textContent = `${pct}%`;
    simScreen?.style.setProperty("--sim-clock-scale", (pct / 100).toFixed(2));
  });

  // Icon pack toggle
  document.querySelectorAll("[data-pack]").forEach((btn) => {
    btn.addEventListener("click", () => {
      document.querySelectorAll("[data-pack]").forEach((b) => b.classList.toggle("active", b === btn));
      const pack = btn.dataset.pack;
      document.querySelectorAll(".sim-icon").forEach((ic) => {
        ic.classList.toggle("pack-gradient", pack === "gradient");
        ic.classList.toggle("pack-system", pack === "system");
      });
    });
  });

  // Icon shape
  document.querySelectorAll("[data-shape]").forEach((btn) => {
    btn.addEventListener("click", () => {
      document.querySelectorAll("[data-shape]").forEach((b) => b.classList.toggle("active", b === btn));
      const shape = btn.dataset.shape;
      document.querySelectorAll(".sim-icon").forEach((ic) => {
        ic.classList.remove("shape-circle", "shape-square", "shape-squircle", "shape-teardrop");
        ic.classList.add(`shape-${shape}`);
      });
    });
  });

  // Accent swatches
  document.querySelectorAll("[data-accent]").forEach((btn) => {
    btn.addEventListener("click", () => {
      document.querySelectorAll("[data-accent]").forEach((b) => b.classList.toggle("active", b === btn));
      simScreen?.style.setProperty("--sim-accent", btn.dataset.accent);
    });
  });

  // Clock tap -> Alarm toast
  document.getElementById("sim-clock")?.addEventListener("click", () => {
    showSimToast(currentLang === "en" ? "Opened Alarms" : "Đã mở Báo thức");
  });

  // Dismiss & restore notification
  const simNotif = document.getElementById("sim-notif");
  simNotif?.addEventListener("click", () => {
    simNotif.classList.add("dismissed");
    showSimToast(currentLang === "en" ? "Notification dismissed" : "Đã xoá thông báo");
  });
  document.getElementById("ctrl-restore-notif")?.addEventListener("click", () => {
    simNotif?.classList.remove("dismissed");
  });

  // Wave alphabet scrub
  const wave = document.getElementById("sim-wave");
  if (wave) {
    const letters = Array.from(wave.querySelectorAll("span"));
    const rows = Array.from(document.querySelectorAll(".sim-app-row"));
    const clearWave = () => {
      letters.forEach((l) => l.classList.remove("active"));
      rows.forEach((r) => r.classList.remove("wave-active"));
    };
    const updateWave = (clientY) => {
      const rect = wave.getBoundingClientRect();
      const idx = Math.max(0, Math.min(letters.length - 1, Math.floor(((clientY - rect.top) / rect.height) * letters.length)));
      clearWave();
      letters[idx].classList.add("active");
      const ch = letters[idx].textContent.trim();
      rows.forEach((r) => {
        if (r.dataset.letter === ch) r.classList.add("wave-active");
      });
    };
    wave.addEventListener("pointermove", (e) => { if (e.buttons || e.pointerType === "mouse") updateWave(e.clientY); });
    wave.addEventListener("pointerdown", (e) => updateWave(e.clientY));
    wave.addEventListener("pointerleave", clearWave);
    wave.addEventListener("pointerup", clearWave);
  }

  // Scroll Reveal (also immediately reveal elements in viewport on load)
  const revealAllVisible = () => {
    document.querySelectorAll("[data-reveal]:not(.in-view)").forEach((el) => {
      const r = el.getBoundingClientRect();
      if (r.top < window.innerHeight + 80) el.classList.add("in-view");
    });
  };
  const observer = new IntersectionObserver(
    (entries) => {
      entries.forEach((en) => {
        if (en.isIntersecting) {
          en.target.classList.add("in-view");
          observer.unobserve(en.target);
        }
      });
    },
    { threshold: 0.05 }
  );
  document.querySelectorAll("[data-reveal]").forEach((el) => observer.observe(el));
  window.addEventListener("load", revealAllVisible);
  setTimeout(revealAllVisible, 80);
})();
