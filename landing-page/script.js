(() => {
  const LANG_KEY = "mlauncher_lang";
  let currentLang = localStorage.getItem(LANG_KEY) === "en" ? "en" : "vi";
  let benchMode = "background";
  let installTab = "android";

  // Structured bilingual data drafted via local Ollama (gemma4:latest) & refined for accuracy
  const DATA = {
    bench: {
      background: {
        vivoPillVi: "Nhẹ hơn 4.99x",
        vivoPillEn: "4.99x lighter",
        vivoStock: "487.5 MB",
        vivoStockW: "92%",
        vivoMlVi: "97.7 MB (−80.0%)",
        vivoMlEn: "97.7 MB (−80.0%)",
        vivoMlW: "18.5%",
        tecnoPillVi: "Nhẹ hơn 2.17x",
        tecnoPillEn: "2.17x lighter",
        tecnoStock: "160.7 MB",
        tecnoStockW: "30.4%",
        tecnoMlVi: "74.0 MB (−53.9%)",
        tecnoMlEn: "74.0 MB (−53.9%)",
        tecnoMlW: "14%"
      },
      active: {
        vivoPillVi: "Nhẹ hơn 3.61x",
        vivoPillEn: "3.61x lighter",
        vivoStock: "529.1 MB",
        vivoStockW: "100%",
        vivoMlVi: "146.4 MB (−72.3%)",
        vivoMlEn: "146.4 MB (−72.3%)",
        vivoMlW: "27.7%",
        tecnoPillVi: "Nhẹ hơn 2.55x",
        tecnoPillEn: "2.55x lighter",
        tecnoStock: "203.0 MB",
        tecnoStockW: "38.4%",
        tecnoMlVi: "79.5 MB (−60.8%)",
        tecnoMlEn: "79.5 MB (−60.8%)",
        tecnoMlW: "15%"
      }
    },
    install: {
      android: {
        vi: [
          "Tải và cài đặt file M-Launcher-v1.0.0.apk (chữ ký v2/v3, arm64-v8a).",
          "Đặt M Launcher làm ứng dụng Màn hình chính mặc định trong Cài đặt Android.",
          "Mở Cài đặt M Launcher để bật quyền Thông báo, chọn bộ icon vector M Linear Gradient, hình dạng và màu sắc."
        ],
        en: [
          "Download and install M-Launcher-v1.0.0.apk (v2/v3 signed, arm64-v8a).",
          "Set M Launcher as your default Home app in Android Settings.",
          "Open M Launcher Settings to enable notifications, M Linear Gradient vector icons, shapes, and accent color."
        ]
      },
      vivo: {
        vi: [
          "Cài M-Launcher-v1.0.0.apk và xác nhận quyền cài đặt trên OriginOS; chọn M Launcher làm trình khởi chạy mặc định.",
          "Vào Cài đặt M Launcher → Tần số quét tối đa → chọn 120 Hz (hoặc 144 Hz) thay vì Mặc định 60 Hz.",
          "Để hết chớp đen nền ~0.6s khi mở khoá vân tay: vào Cài đặt M Launcher → Giao diện & Chủ đề → Ảnh nền chống chớp đen (Vivo / OriginOS) → chọn lại ảnh nền của bạn (0 quyền bộ nhớ)."
        ],
        en: [
          "Install M-Launcher-v1.0.0.apk and confirm on OriginOS; set M Launcher as your default launcher.",
          "In M Launcher Settings → Max Refresh Rate → choose 120 Hz (or 144 Hz) instead of 60 Hz default.",
          "To eliminate the ~0.6s black wallpaper flash on fingerprint unlock: open M Launcher Settings → Look & Themes → Anti-Black Wallpaper (Vivo / OriginOS) → pick your wallpaper (zero storage permission)."
        ]
      },
      tecno: {
        vi: [
          "Cài APK M-Launcher-v1.0.0.apk và đặt M Launcher làm màn hình chính mặc định trên HiOS.",
          "Bật Truy cập thông báo trong cài đặt hệ thống để hiện thẻ thông báo nổi co giãn và vuốt ngang xoá.",
          "Chọn bộ vector tích hợp M Linear Gradient (tự lấy màu từ icon gốc) hoặc nạp gói icon CH Play (ADW/Nova/Apex)."
        ],
        en: [
          "Install M-Launcher-v1.0.0.apk and set M Launcher as your default Home app on HiOS.",
          "Enable Notification Access in system settings for auto-sizing floating notification cards and swipe-to-dismiss.",
          "Enable the built-in M Linear Gradient vector pack (original-icon colors) or load any Play Store ADW/Nova/Apex pack."
        ]
      }
    },
    changelog: [
      {
        tag_vi: "HIỆU NĂNG",
        tag_en: "PERFORMANCE",
        sub_vi: "Lõi Rust 571 KB",
        sub_en: "571 KB Rust Core",
        title_vi: "Mượt chuẩn 120/144 Hz, tiết kiệm tới 80% RAM",
        title_en: "120/144 Hz Smooth, Up to 80% Less RAM",
        desc_vi: "Toàn bộ bố cục, vật lý cuộn, chuyển cảnh mờ-trượt Home ↔ Tất cả ứng dụng và hiệu ứng mở app ClipReveal vận hành trong thư viện Rust native libmlauncher.so (căn trang ELF 16 KB), giữ GPU frame time chỉ ~4 ms.",
        desc_en: "Layout, scroll physics, Home ↔ All Apps cross-fade/parallax transitions, and ClipReveal app launches run natively inside libmlauncher.so (16 KB ELF aligned) with ~4 ms GPU frame times."
      },
      {
        tag_vi: "BIỂU TƯỢNG",
        tag_en: "ICONS",
        sub_vi: "M Linear Gradient",
        sub_en: "M Linear Gradient",
        title_vi: "Bộ icon vector tự phối màu từ ứng dụng gốc",
        title_en: "Vector Icon Pack Colored from Stock Icons",
        desc_vi: "Tự động trích xuất 1–3 sắc màu thương hiệu qua biểu đồ HSV 24 ô (ưu tiên lớp foreground của adaptive icon, bạc ngọc trai cho icon đơn sắc) với hơn 60 biểu tượng Việt Nam & quốc tế vẽ riêng, 7 mặt nạ hình dạng và hỗ trợ gói ADW/Nova/Apex CH Play.",
        desc_en: "Extracts 1–3 brand hues via a 24-bin HSV histogram (adaptive foreground weighted, pearl-silver for monochrome) with 60+ bespoke Vietnamese & global glyphs, 7 icon masks, and Play Store ADW/Nova/Apex pack support."
      },
      {
        tag_vi: "MỘT TAY",
        tag_en: "ONE-HANDED",
        sub_vi: "Wave & Tìm kiếm",
        sub_en: "Wave & Search",
        title_vi: "Rê cạnh A–Z & Hộp tìm kiếm nổi gọn gàng",
        title_en: "A–Z Edge Wave & Compact Floating Search",
        desc_vi: "Rê ngón cái dọc cạnh phải để chạm ngay tới mọi ứng dụng chỉ bằng một tay. Hộp tìm kiếm nổi giữ màn hình tối giản và tự giãn mượt (ChangeBounds 180 ms) theo đúng kết quả ứng dụng tiếng Việt không dấu, danh bạ và máy tính.",
        desc_en: "Glide your thumb along the right edge to reach any app one-handed. The floating search card stays compact and expands smoothly (180 ms ChangeBounds) for diacritic-free Vietnamese apps, contacts, and math."
      },
      {
        tag_vi: "THÔNG BÁO",
        tag_en: "ALERTS & TOOLS",
        sub_vi: "Thẻ kính mờ",
        sub_en: "Frosted Cards",
        title_vi: "Thẻ thông báo tương tác, Báo thức & Thời tiết gốc",
        title_en: "Interactive Alerts, Alarms & Stock Weather",
        desc_vi: "Thẻ kính mờ tóm tắt và chi tiết tự co giãn (giới hạn 68% màn hình), hỗ trợ trả lời nhanh, vuốt ngang để xoá và mở ứng dụng trực tiếp trên Android 14–17. Chạm đồng hồ mở Báo thức; chạm Thời tiết hoặc thông báo thời tiết mở thẳng app Thời tiết mặc định.",
        desc_en: "Auto-sizing frosted summary and detail cards (capped at 68% height) with quick reply, swipe-to-dismiss, and direct Android 14–17 launches. Tap the clock for Alarms; tap Weather or weather alerts for the stock Weather app."
      },
      {
        tag_vi: "MỞ KHOÁ",
        tag_en: "INSTANT UNLOCK",
        sub_vi: "Phản hồi 0–1 ms",
        sub_en: "0–1 ms Resume",
        title_vi: "Trở về màn hình chính tức thì, mượt trên mọi ROM",
        title_en: "Instant Home Resume on Every ROM",
        desc_vi: "Kiến trúc onResume() không IPC chặn UI cho tốc độ phản hồi 0–1 ms và tương thích tự nhiên với màn hình LTPO/UDFPS Android 11–17. Kèm tuỳ chọn ảnh nền đệm RGB_565 (Android Photo Picker, không cần quyền bộ nhớ) giúp hiển thị nền ngay lập tức trên Vivo/OriginOS.",
        desc_en: "Zero-IPC onResume() delivers 0–1 ms response times with seamless LTPO/UDFPS harmony on Android 11–17. Optional RGB_565 wallpaper underlay (Android Photo Picker, zero storage permission) keeps wallpapers instant on Vivo/OriginOS."
      },
      {
        tag_vi: "RIÊNG TƯ",
        tag_en: "PRIVACY & CRAFT",
        sub_vi: "100% Cục bộ",
        sub_en: "100% On-Device",
        title_vi: "Thiết kế tĩnh lặng, bảo mật tuyệt đối trên thiết bị",
        title_en: "Calm Design, Strictly Local Privacy",
        desc_vi: "Menu chữ đậm tối giản không emoji rối mắt, vuốt xuống giới hạn nửa dưới màn hình tránh xung đột cử chỉ hệ thống, ẩn thanh trạng thái đồng bộ, tự đổi VI/EN và sao lưu JSON cục bộ (mlauncher_config.json) — 0 tài khoản, 0 quảng cáo, 0 theo dõi.",
        desc_en: "Clean bold typographic menus free of emoji clutter, lower-half swipe-down gesture protection, synced Hide Status Bar, automatic VI/EN language, and local JSON backup (mlauncher_config.json) — zero accounts, ads, or tracking."
      }
    ],
    faq: [
      {
        q_vi: "Tại sao M Launcher viết bằng Rust và dung lượng chỉ 725 KB?",
        q_en: "Why is M Launcher written in Rust and only 725 KB?",
        a_vi: "Rust cho hiệu suất mã máy gốc và an toàn bộ nhớ mà không cần runtime nặng. Toàn bộ bố cục, vật lý 144 Hz, cử chỉ và tìm kiếm nằm gọn trong thư viện 571 KB libmlauncher.so căn trang 16 KB.",
        a_en: "Rust delivers native performance and memory safety without bulky frameworks. Layout, 144 Hz physics, gestures, and search fit inside a 571 KB 16 KB-aligned libmlauncher.so."
      },
      {
        q_vi: "Làm sao khắc phục hiện tượng chớp đen hình nền ~0.6s khi mở khoá vân tay trên Vivo / OriginOS?",
        q_en: "How do I fix the ~0.6s black wallpaper flash during fingerprint unlock on Vivo / OriginOS?",
        a_vi: "OriginOS chạy chuyển cảnh SnapshotWindow và giữ ẩn lớp ImageWallpaper của launcher bên thứ 3 suốt 550–640 ms. Vào Cài đặt M Launcher → Giao diện & Chủ đề → Ảnh nền chống chớp đen (Vivo / OriginOS) rồi chọn lại ảnh nền qua Photo Picker (không cần quyền bộ nhớ). M Launcher sẽ vẽ nền ngay từ Frame #1 (0 ms).",
        a_en: "OriginOS runs a SnapshotWindow transition that keeps ImageWallpaper hidden for ~550–640 ms on third-party launchers. Open M Launcher Settings → Look & Themes → Anti-Black Wallpaper (Vivo / OriginOS) and pick your wallpaper via Photo Picker (zero storage permission) for instant 0 ms rendering."
      },
      {
        q_vi: "Chạm vào Thời tiết hoặc thông báo thời tiết sẽ mở ứng dụng nào?",
        q_en: "What happens when I tap Weather or a weather notification?",
        a_vi: "Cả widget Thời tiết trên màn hình chính (3 tầng dự phòng) lẫn thông báo thời tiết từ Google App đều mở thẳng ứng dụng Thời tiết mặc định trên máy thay vì chuyển hướng sang trình duyệt.",
        a_en: "Both the Home Weather widget (3-tier resolver) and Google App weather notifications launch your device's stock Weather app directly instead of opening a browser."
      },
      {
        q_vi: "Làm sao RAM của M Launcher thấp hơn tới 54–80% so với OriginOS/HiOS?",
        q_en: "How does M Launcher use 54–80% less RAM than OriginOS/HiOS?",
        a_vi: "Ứng dụng loại bỏ hoàn toàn các tiến trình nền nặng nề, widget quảng cáo và Java Heap cồng kềnh, chỉ dùng cache bitmap giới hạn kết hợp lõi xử lý Rust native.",
        a_en: "It eliminates heavy background feeds, ad services, and oversized Java heaps — combining bounded bitmap caches with a lean native Rust core."
      },
      {
        q_vi: "Làm cách nào để khoá 120/144 Hz trên vivo và TECNO?",
        q_en: "How do I lock 120/144 Hz on vivo and TECNO?",
        a_vi: "Vào Cài đặt M Launcher → Tần số quét tối đa và chọn 120 Hz hoặc 144 Hz. Nếu để Mặc định hệ thống, OriginOS trên vivo sẽ tự giữ 60 Hz khi không cuộn mạnh.",
        a_en: "Open M Launcher Settings → Max Refresh Rate and select 120 Hz or 144 Hz. Leaving it on System Default lets OriginOS stay at 60 Hz."
      },
      {
        q_vi: "Vì sao bộ icon tải từ kho chủ đề riêng của vivo/TECNO không áp dụng được?",
        q_en: "Why don't OEM theme store icons apply automatically?",
        a_vi: "Kho chủ đề của vivo và TECNO khoá icon bằng quyền hệ thống đặc quyền nên app bên thứ ba chỉ nhận icon gốc. Bạn có thể bật ngay bộ vector tích hợp M Linear Gradient hoặc dùng gói ADW/Nova/Apex từ CH Play.",
        a_en: "vivo and TECNO lock theme store icons behind privileged system permissions. You can enable the built-in M Linear Gradient vector pack or load any ADW/Nova/Apex pack from Google Play."
      },
      {
        q_vi: "Bộ icon M Linear Gradient lấy màu như thế nào?",
        q_en: "How does M Linear Gradient pick colors for each app?",
        a_vi: "Hoàn toàn cục bộ trên máy không cần mạng: ứng dụng lấy mẫu bitmap nhỏ 32×32 của icon gốc (ưu tiên lớp foreground của adaptive icon), tách tối đa 3 sắc thương hiệu bằng biểu đồ màu HSV 24 ô và tự tăng độ sáng/tương phản cho nét mảnh sắc rõ.",
        a_en: "100% on-device with zero internet: it samples a tiny 32×32 bitmap of each app's original icon (weighting adaptive foregrounds), extracts up to 3 distinct brand hues via a 24-bin HSV histogram, and boosts contrast for crisp legibility."
      },
      {
        q_vi: "Quyền Truy cập thông báo và Trợ năng có an toàn không?",
        q_en: "Are Notification Access and Accessibility safe?",
        a_vi: "Cả hai đều hoàn toàn tuỳ chọn. Thông báo chỉ xử lý cục bộ trong RAM để vẽ thẻ kính mờ; Trợ năng chỉ phục vụ Khoá màn hình nhanh và không bao giờ đọc nội dung màn hình.",
        a_en: "Both are strictly optional. Notifications stay in local RAM to render frosted cards; Accessibility only triggers Quick Lock and never reads screen content."
      },
      {
        q_vi: "Có thể sao lưu và khôi phục cài đặt M Launcher không?",
        q_en: "Can I back up and restore M Launcher settings?",
        a_vi: "Có. Mọi thiết lập của bạn được lưu cục bộ thành tệp JSON (mlauncher_config.json), dễ dàng sao lưu và khôi phục trực tiếp mà không cần đăng nhập đám mây.",
        a_en: "Yes. All preferences live locally in mlauncher_config.json, so you can back up and restore cleanly without any cloud account."
      }
    ]
  };

  function renderBench() {
    const m = DATA.bench[benchMode];
    const set = (id, val) => {
      const el = document.getElementById(id);
      if (el) el.textContent = val;
    };
    const setW = (id, w) => {
      const el = document.getElementById(id);
      if (el) el.style.width = w;
    };
    set("vivo-pill", currentLang === "en" ? m.vivoPillEn : m.vivoPillVi);
    set("vivo-stock-val", m.vivoStock);
    set("vivo-ml-val", currentLang === "en" ? m.vivoMlEn : m.vivoMlVi);
    setW("vivo-stock-bar", m.vivoStockW);
    setW("vivo-ml-bar", m.vivoMlW);

    set("tecno-pill", currentLang === "en" ? m.tecnoPillEn : m.tecnoPillVi);
    set("tecno-stock-val", m.tecnoStock);
    set("tecno-ml-val", currentLang === "en" ? m.tecnoMlEn : m.tecnoMlVi);
    setW("tecno-stock-bar", m.tecnoStockW);
    setW("tecno-ml-bar", m.tecnoMlW);
  }

  function renderInstall() {
    const wrap = document.getElementById("install-steps");
    if (!wrap) return;
    const steps = DATA.install[installTab][currentLang];
    wrap.innerHTML = steps
      .map(
        (txt, i) =>
          `<div class="step-box"><div class="step-num">${i + 1}</div><p>${txt}</p></div>`
      )
      .join("");
  }

  function renderChangelog() {
    const wrap = document.getElementById("changelog-list");
    if (!wrap) return;
    wrap.innerHTML = DATA.changelog
      .map(
        (item) => `
        <article class="timeline-item">
          <div class="timeline-head">
            <span class="ver-pill">${currentLang === "en" ? item.tag_en : item.tag_vi}</span>
            <span class="build-tag">${currentLang === "en" ? item.sub_en : item.sub_vi}</span>
          </div>
          <h4>${currentLang === "en" ? item.title_en : item.title_vi}</h4>
          <p>${currentLang === "en" ? item.desc_en : item.desc_vi}</p>
        </article>`
      )
      .join("");
  }

  function renderFaq() {
    const wrap = document.getElementById("faq-list");
    if (!wrap) return;
    wrap.innerHTML = DATA.faq
      .map(
        (item, idx) => `
        <div class="faq-item${idx === 0 ? " open" : ""}">
          <button type="button" class="faq-q" aria-expanded="${idx === 0 ? "true" : "false"}">
            <span>${currentLang === "en" ? item.q_en : item.q_vi}</span>
            <svg class="faq-chevron" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
              <polyline points="6 9 12 15 18 9" />
            </svg>
          </button>
          <div class="faq-a" style="max-height:${idx === 0 ? "220px" : "0"}">
            <div class="faq-a-inner">${currentLang === "en" ? item.a_en : item.a_vi}</div>
          </div>
        </div>`
      )
      .join("");

    wrap.querySelectorAll(".faq-q").forEach((btn) => {
      btn.addEventListener("click", () => {
        const item = btn.closest(".faq-item");
        const answer = item.querySelector(".faq-a");
        const isOpen = item.classList.contains("open");
        wrap.querySelectorAll(".faq-item").forEach((other) => {
          other.classList.remove("open");
          other.querySelector(".faq-q").setAttribute("aria-expanded", "false");
          other.querySelector(".faq-a").style.maxHeight = "0";
        });
        if (!isOpen) {
          item.classList.add("open");
          btn.setAttribute("aria-expanded", "true");
          answer.style.maxHeight = answer.scrollHeight + "px";
        }
      });
    });
  }

  function updateClock() {
    const timeEl = document.getElementById("demo-clock-time");
    const statusTimeEl = document.getElementById("demo-status-time");
    const dateEl = document.getElementById("demo-date");
    if (!timeEl) return;

    const now = new Date();
    const formatted = `${String(now.getHours()).padStart(2, "0")}:${String(now.getMinutes()).padStart(2, "0")}`;
    timeEl.textContent = formatted;
    if (statusTimeEl) statusTimeEl.textContent = formatted;

    if (dateEl) {
      const d = now.getDate();
      const m = now.getMonth() + 1;
      const days =
        currentLang === "en"
          ? ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"]
          : ["CN", "Thứ 2", "Thứ 3", "Thứ 4", "Thứ 5", "Thứ 6", "Thứ 7"];
      dateEl.textContent = `${days[now.getDay()]}, ${d}/${m}`;
    }
  }

  function applyLanguage(lang) {
    currentLang = lang === "en" ? "en" : "vi";
    localStorage.setItem(LANG_KEY, currentLang);
    document.documentElement.lang = currentLang;

    document.querySelectorAll(".lang-btn").forEach((btn) => {
      btn.classList.toggle("active", btn.dataset.lang === currentLang);
    });

    document.querySelectorAll("[data-vi][data-en]").forEach((el) => {
      const next = el.dataset[currentLang];
      if (typeof next === "string") {
        el.textContent = next;
      }
    });

    updateClock();
    renderBench();
    renderInstall();
    renderChangelog();
    renderFaq();

    const restoreBtn = document.getElementById("demo-notif-restore");
    if (restoreBtn) {
      restoreBtn.textContent =
        currentLang === "en"
          ? "Notification dismissed — tap to restore"
          : "Đã xoá thông báo — bấm để hiện lại";
    }
  }

  document.querySelectorAll(".lang-btn").forEach((btn) => {
    btn.addEventListener("click", () => applyLanguage(btn.dataset.lang));
  });

  // Benchmark mode tabs
  document.querySelectorAll("[data-bench-mode]").forEach((btn) => {
    btn.addEventListener("click", () => {
      benchMode = btn.dataset.benchMode;
      document.querySelectorAll("[data-bench-mode]").forEach((b) => b.classList.toggle("active", b === btn));
      renderBench();
    });
  });

  // Install guide tabs
  document.querySelectorAll("[data-install-tab]").forEach((btn) => {
    btn.addEventListener("click", () => {
      installTab = btn.dataset.installTab;
      document.querySelectorAll("[data-install-tab]").forEach((b) => b.classList.toggle("active", b === btn));
      renderInstall();
    });
  });

  // Toast helper
  let toastTimer = null;
  function showToast(msgVi, msgEn) {
    const toast = document.getElementById("demo-toast");
    if (!toast) return;
    toast.textContent = currentLang === "en" ? msgEn : msgVi;
    toast.classList.add("visible");
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => toast.classList.remove("visible"), 2200);
  }

  // Live Clock tap -> Alarms feedback
  const clockBtn = document.getElementById("demo-clock-btn");
  if (clockBtn) {
    clockBtn.addEventListener("click", () => {
      showToast(
        "Đã gọi ACTION_SHOW_ALARMS → mở Đồng hồ báo thức",
        "Triggered ACTION_SHOW_ALARMS → opening Alarms app"
      );
    });
  }

  // Live Weather chip tap -> Native stock Weather app feedback
  const weatherBtn = document.getElementById("demo-weather-btn");
  if (weatherBtn) {
    weatherBtn.addEventListener("click", (e) => {
      e.stopPropagation();
      showToast(
        "Mở ứng dụng Thời tiết mặc định của máy (không mở tìm kiếm web)",
        "Opening device's native Weather app (never web search)"
      );
    });
  }

  // Live Icon Pack, Shape & Accent Color Customizer
  const demoScreen = document.getElementById("demo-screen");
  const packLabels = {
    linear: {
      vi: "Đã chọn bộ icon: M Linear Gradient (màu từ icon gốc)",
      en: "Icon pack: M Linear Gradient (original-icon colors)"
    },
    system: {
      vi: "Đã chọn bộ icon: Mặc định hệ thống",
      en: "Icon pack: System Default"
    },
    mono: {
      vi: "Đã chọn bộ icon: Đơn sắc đồng bộ màu nhấn",
      en: "Icon pack: Synced Monochrome"
    }
  };
  document.querySelectorAll("#pack-picker .pack-btn").forEach((btn) => {
    btn.addEventListener("click", () => {
      const pack = btn.dataset.pack;
      document.querySelectorAll("#pack-picker .pack-btn").forEach((b) => b.classList.toggle("active", b === btn));
      if (demoScreen) demoScreen.dataset.pack = pack;
      const msg = packLabels[pack] || packLabels.linear;
      showToast(msg.vi, msg.en);
    });
  });

  document.querySelectorAll("#shape-picker .shape-btn").forEach((btn) => {
    btn.addEventListener("click", () => {
      const shape = btn.dataset.shape;
      document.querySelectorAll("#shape-picker .shape-btn").forEach((b) => b.classList.toggle("active", b === btn));
      if (demoScreen) demoScreen.dataset.shape = shape;
      if (demoScreen && demoScreen.dataset.pack === "linear") {
        showToast(
          `Đã chọn khung ${shape} (áp dụng cho Mặc định & Đơn sắc)`,
          `Shape set to ${shape} (visible on System & Mono packs)`
        );
      } else {
        showToast(`Đã đổi hình dạng biểu tượng: ${shape}`, `Icon shape updated: ${shape}`);
      }
    });
  });

  document.querySelectorAll("#color-picker .color-swatch").forEach((btn) => {
    btn.addEventListener("click", () => {
      const color = btn.dataset.color;
      const rgb = btn.dataset.rgb;
      document.querySelectorAll("#color-picker .color-swatch").forEach((b) => b.classList.toggle("active", b === btn));
      if (demoScreen) {
        demoScreen.style.setProperty("--demo-accent", color);
      }
      if (rgb) {
        document.documentElement.style.setProperty("--accent-rgb", rgb);
      }
      showToast("Đã đồng bộ màu sắc đồng hồ, thông báo & tên app", "Synced accent color across clock, cards & labels");
    });
  });

  // Swipeable frosted notification card
  const notifWrap = document.getElementById("demo-notif-wrap");
  function mountNotificationListeners() {
    const card = document.getElementById("demo-notif");
    const dismissBtn = document.getElementById("demo-notif-dismiss");
    if (!card || !notifWrap) return;

    const originalHtml = card.outerHTML;
    let startX = 0;
    let deltaX = 0;
    let dragging = false;

    function dismissCard() {
      card.style.opacity = "0";
      card.style.transform = `translateX(${deltaX < 0 ? -180 : 180}px)`;
      setTimeout(() => {
        notifWrap.innerHTML = `<button type="button" class="demo-notif-restore" id="demo-notif-restore">${
          currentLang === "en"
            ? "Notification dismissed — tap to restore"
            : "Đã xoá thông báo — bấm để hiện lại"
        }</button>`;
        const restoreBtn = document.getElementById("demo-notif-restore");
        if (restoreBtn) {
          restoreBtn.addEventListener("click", () => {
            notifWrap.innerHTML = originalHtml;
            applyLanguage(currentLang);
            mountNotificationListeners();
          });
        }
      }, 170);
      showToast("Đã vuốt xoá thông báo xem nhanh", "Dismissed quick-view notification");
    }

    if (dismissBtn) {
      dismissBtn.addEventListener("click", (e) => {
        e.stopPropagation();
        deltaX = 120;
        dismissCard();
      });
    }

    card.addEventListener("pointerdown", (e) => {
      if (e.target.closest("#demo-notif-dismiss")) return;
      dragging = true;
      startX = e.clientX;
      deltaX = 0;
      card.setPointerCapture(e.pointerId);
      card.style.transition = "none";
    });

    card.addEventListener("pointermove", (e) => {
      if (!dragging) return;
      deltaX = e.clientX - startX;
      card.style.transform = `translateX(${deltaX}px)`;
      card.style.opacity = String(Math.max(0.24, 1 - Math.abs(deltaX) / 180));
    });

    function endDrag() {
      if (!dragging) return;
      dragging = false;
      card.style.transition = "transform 0.2s ease, opacity 0.2s ease";
      if (Math.abs(deltaX) > 64) {
        dismissCard();
      } else {
        card.style.transform = "translateX(0)";
        card.style.opacity = "1";
        if (Math.abs(deltaX) < 8) {
          showToast(
            "Chi tiết thông báo: toàn văn bản, Mở ứng dụng, Trả lời & Xoá",
            "Detail sheet: full text, Open App, Reply & Dismiss"
          );
        }
      }
      deltaX = 0;
    }

    card.addEventListener("pointerup", endDrag);
    card.addEventListener("pointercancel", endDrag);
  }
  mountNotificationListeners();

  // Wave Alphabet scrubber
  const waveStrip = document.getElementById("wave-strip");
  const waveBubble = document.getElementById("wave-bubble");
  const appRows = Array.from(document.querySelectorAll(".demo-app-row"));

  if (waveStrip && waveBubble) {
    const letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZ".split("");
    const spans = letters.map((ch) => {
      const span = document.createElement("span");
      span.className = "wave-letter";
      span.textContent = ch;
      waveStrip.appendChild(span);
      return span;
    });

    function scrubAt(clientY) {
      const rect = waveStrip.getBoundingClientRect();
      const rel = Math.max(0, Math.min(1, (clientY - rect.top) / rect.height));
      const idx = Math.min(letters.length - 1, Math.floor(rel * letters.length));
      const activeLetter = letters[idx];

      waveBubble.textContent = activeLetter;
      waveBubble.style.top = `${72 + rel * rect.height}px`;
      waveBubble.classList.add("visible");

      spans.forEach((sp, i) => {
        const dist = Math.abs(i - idx);
        if (dist <= 3) {
          const factor = 1 - dist / 4;
          sp.style.transform = `translateX(${-factor * 12}px) scale(${1 + factor * 0.55})`;
          sp.classList.toggle("active", dist === 0);
        } else {
          sp.style.transform = "";
          sp.classList.remove("active");
        }
      });

      const hasExact = appRows.some((r) => r.dataset.letter === activeLetter);
      appRows.forEach((row) => {
        const match = hasExact ? row.dataset.letter === activeLetter : row.dataset.letter >= activeLetter;
        row.classList.toggle("highlighted", hasExact && match);
        row.classList.toggle("dimmed", !match);
      });
    }

    function clearScrub() {
      waveBubble.classList.remove("visible");
      spans.forEach((sp) => {
        sp.style.transform = "";
        sp.classList.remove("active");
      });
      appRows.forEach((row) => {
        row.classList.remove("highlighted", "dimmed");
      });
    }

    let scrubbing = false;
    waveStrip.addEventListener("pointerdown", (e) => {
      scrubbing = true;
      waveStrip.setPointerCapture(e.pointerId);
      scrubAt(e.clientY);
    });
    waveStrip.addEventListener("pointermove", (e) => {
      if (scrubbing || e.pointerType === "mouse") scrubAt(e.clientY);
    });
    waveStrip.addEventListener("pointerup", () => {
      scrubbing = false;
      clearScrub();
    });
    waveStrip.addEventListener("pointerleave", () => {
      if (!scrubbing) clearScrub();
    });
  }

  // Reveal animations & SVG Ring Gauges
  const circumference = 2 * Math.PI * 42;
  function animateGauges() {
    document.querySelectorAll(".gauge-fg[data-pct]").forEach((circle) => {
      const pct = Math.max(0, Math.min(100, parseFloat(circle.dataset.pct) || 0));
      circle.style.strokeDasharray = String(circumference);
      circle.style.strokeDashoffset = String(circumference * (1 - pct / 100));
    });
  }

  if ("IntersectionObserver" in window) {
    const revObs = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting) {
            entry.target.classList.add("in-view");
            if (entry.target.classList.contains("gauges-grid")) {
              animateGauges();
            }
            revObs.unobserve(entry.target);
          }
        });
      },
      { threshold: 0.14 }
    );
    document.querySelectorAll("[data-reveal]").forEach((el) => revObs.observe(el));
  } else {
    document.querySelectorAll("[data-reveal]").forEach((el) => el.classList.add("in-view"));
    animateGauges();
  }

  setInterval(updateClock, 1000);
  applyLanguage(currentLang);
})();
