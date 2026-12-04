// Chat box tư vấn: chỉ hiện ở các trang cửa hàng (có footer). Mọi nội dung được gán bằng textContent.
//
// Luồng tóm tắt:
//   1. Trang nạp file này (layout.html chỉ nạp khi chat được bật) -> dựng nút chat, khung chat bằng JavaScript.
//   2. Lần đầu mở khung -> GET /api/chat lấy lại lịch sử hội thoại đang lưu trong session.
//   3. Bấm Gửi -> POST /api/chat {message} kèm token CSRF -> server trả 2 mục mới (câu của khách, câu của trợ lý).
//   4. Vẽ bong bóng chữ và thẻ sản phẩm (link tới /products/{id}).
// Phía server: ChatController -> ShopChatService -> ChatModelClient.
(() => {
 // Đường dẫn gốc của ứng dụng, suy ra từ địa chỉ của chính file này (phòng khi app chạy dưới một context path).
 const base = new URL(document.currentScript.src).pathname.replace(/js\/chat\.js$/, "");

 // window.onPage (định nghĩa trong app.js) chạy lại mỗi lần chuyển trang bằng htmx, nên khung chat được dựng lại cho trang mới.
 window.onPage(() => {
  // Thẻ meta này do layout.html tạo (chứa token CSRF). Không có meta hoặc trang không có footer thì không hiện chat.
  const token = document.querySelector('meta[name="chat-csrf"]');
  if (!token || !document.querySelector(".site-footer")) return;

  const endpoint = base + "api/chat";

  // Các khóa lưu trong sessionStorage để đổi trang vẫn nhớ trạng thái (đóng tab thì mất).
  const OPEN_KEY = "pcspace-chat-open";       // khung đang mở
  const UNREAD_KEY = "pcspace-chat-unread";   // còn tin chưa đọc (hiện chấm đỏ)
  const GREETED_KEY = "pcspace-chat-greeted"; // đã hiện lời chào nhỏ rồi
  const GREETING = "Xin chào! Bạn cần mình giúp gì không?";

  // ---------- Hàm tiện ích ----------

  // Tạo một phần tử HTML. Chữ luôn gán bằng textContent nên không có nguy cơ chèn HTML.
  const element = (tag, className, text) => {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined) node.textContent = text;
    return node;
  };

  // Đọc/ghi sessionStorage có bắt lỗi (trình duyệt ở chế độ riêng tư có thể chặn).
  const stored = key => { try { return sessionStorage.getItem(key); } catch (ignored) { return null; } };
  const store = (key, value) => { try { sessionStorage.setItem(key, value); } catch (ignored) { /* chế độ riêng tư */ } };

  // Tạo icon SVG lấy từ /images/icons.svg theo tên (cùng bộ icon với fragment icon(name) trong layout.html).
  const icon = name => {
    const ns = "http://www.w3.org/2000/svg";
    const svg = document.createElementNS(ns, "svg");
    svg.setAttribute("class", "icon");
    svg.setAttribute("aria-hidden", "true");
    const use = document.createElementNS(ns, "use");
    use.setAttribute("href", base + "images/icons.svg#" + name);
    svg.append(use);
    return svg;
  };

  // ---------- Dựng giao diện ----------

  // Nút tròn mở khung chat ở góc màn hình, kèm chấm đỏ báo tin chưa đọc.
  const toggle = element("button", "chat-toggle");
  toggle.type = "button";
  toggle.setAttribute("aria-expanded", "false");
  toggle.setAttribute("aria-controls", "chat-panel");
  const dot = element("span", "chat-dot");
  toggle.append(icon("chat"), dot);

  // Lời chào nhỏ cạnh nút, chỉ hiện một lần cho khách mới vào.
  const teaser = element("div", "chat-teaser");
  teaser.hidden = true;
  teaser.setAttribute("role", "status");
  const teaserText = element("button", "chat-teaser-text", GREETING);
  teaserText.type = "button";
  const teaserClose = element("button", "chat-teaser-close", "×");
  teaserClose.type = "button";
  teaserClose.setAttribute("aria-label", "Đóng lời chào");
  teaser.append(teaserText, teaserClose);

  // Chấm đỏ: có tin chưa đọc (lời chào với khách mới, hoặc câu trả lời đến khi khung đang đóng).
  const setUnread = unread => {
    dot.hidden = !unread;
    toggle.setAttribute("aria-label", unread ? "Mở khung tư vấn, có tin nhắn mới" : "Mở khung tư vấn");
    store(UNREAD_KEY, unread ? "1" : "");
  };

  // Khung chat: tiêu đề + nút đóng, vùng tin nhắn, dòng lưu ý, ô nhập.
  const panel = element("section", "chat-panel");
  panel.id = "chat-panel";
  panel.hidden = true;
  panel.setAttribute("aria-label", "Trợ lý tư vấn");
  const head = element("div", "chat-head");
  const closeButton = element("button", "chat-close", "×");
  closeButton.type = "button";
  closeButton.setAttribute("aria-label", "Đóng khung chat");
  head.append(element("strong", "", "Trợ lý PCSPACE"), closeButton);
  const log = element("div", "chat-log");   // nơi các bong bóng được thêm vào
  log.setAttribute("role", "log");
  log.setAttribute("aria-live", "polite");  // trình đọc màn hình tự đọc tin mới
  const form = element("form", "chat-form");
  form.setAttribute("hx-boost", "false");   // không để htmx chặn form này, tự xử lý bằng fetch bên dưới
  const input = element("input");
  input.type = "text";
  input.maxLength = 500;                    // trùng giới hạn 500 ký tự ở ChatController
  input.placeholder = "Bạn cần tư vấn gì?";
  input.autocomplete = "off";
  input.setAttribute("aria-label", "Câu hỏi cho trợ lý");
  const send = element("button", "chat-send", "Gửi");
  send.type = "submit";
  form.append(input, send);
  panel.append(head, log, element("p", "chat-note", "AI có thể trả lời sai. Đừng nhập số điện thoại, địa chỉ hay mật khẩu."), form);
  document.body.append(toggle, teaser, panel);
  document.body.classList.add("has-chat");

  // ---------- Hiển thị tin nhắn ----------

  const scrollDown = () => { log.scrollTop = log.scrollHeight; };

  // Thêm một bong bóng chữ. kind = "user" (khách) hoặc "bot" (trợ lý). Trả về phần tử để sửa/xóa sau.
  const bubble = (kind, text) => {
    const node = element("p", "chat-message chat-" + kind, text);
    log.append(node);
    scrollDown();
    return node;
  };

  // Thẻ sản phẩm (ảnh, tên, giá) bấm vào mở trang chi tiết. Dữ liệu do server lấy từ DB.
  const card = product => {
    const link = element("a", "chat-product");
    link.href = base + "products/" + product.id;
    const image = new Image(48, 48);
    image.src = product.imageUrl || base + "images/product-pc.svg";   // không có ảnh thì dùng ảnh mặc định
    image.alt = "";
    const info = element("span", "chat-product-info");
    info.append(element("span", "chat-product-name", product.name),
      element("span", "chat-product-price", product.price + (product.inStock ? "" : " · Hết hàng")));
    link.append(image, info);
    return link;
  };

  // Vẽ một mục hội thoại: bong bóng chữ, rồi các thẻ sản phẩm kèm theo (nếu có).
  const show = entry => {
    bubble(entry.role === "user" ? "user" : "bot", entry.text);
    (entry.products || []).forEach(product => log.append(card(product)));
    scrollDown();
  };

  // ---------- Tải lịch sử ----------

  let loaded = false, busy = false;   // loaded: đã tải lịch sử chưa; busy: đang chờ trả lời (chặn gửi chồng)

  // Chạy một lần khi mở khung lần đầu: hiện lời chào rồi nạp lại lịch sử từ server (GET /api/chat).
  const load = async () => {
    if (loaded) return;
    loaded = true;
    bubble("bot", GREETING + " Hãy cho mình biết nhu cầu và ngân sách, ví dụ: “card chơi game dưới 10 triệu”.");
    try {
      const response = await fetch(endpoint, {headers: {Accept: "application/json"}});
      if (response.ok) (await response.json()).messages.forEach(show);
    } catch (ignored) { /* không tải được lịch sử thì bắt đầu hội thoại mới */ }
  };

  // ---------- Mở / đóng khung ----------

  // open: mở hay đóng; focus: có chuyển con trỏ vào ô nhập (khi mở) hoặc về nút chat (khi đóng) không.
  const setOpen = (open, focus) => {
    panel.hidden = !open;
    toggle.hidden = open;
    toggle.setAttribute("aria-expanded", String(open));
    store(OPEN_KEY, open ? "1" : "");
    if (open) {
      teaser.hidden = true;
      store(GREETED_KEY, "1");
      setUnread(false);
      load();
    }
    if (focus) (open ? input : toggle).focus();
    if (open) scrollDown();
  };
  toggle.addEventListener("click", () => setOpen(true, true));
  closeButton.addEventListener("click", () => setOpen(false, true));
  teaserText.addEventListener("click", () => setOpen(true, true));
  teaserClose.addEventListener("click", () => { teaser.hidden = true; toggle.focus(); });
  panel.addEventListener("keydown", event => { if (event.key === "Escape") setOpen(false, true); });

  // ---------- Gửi câu hỏi ----------

  form.addEventListener("submit", async event => {
    event.preventDefault();   // không tải lại trang
    const message = input.value.trim();
    if (!message || busy) return;
    busy = true;
    send.disabled = true;
    input.value = "";

    // Hiện ngay câu của khách và dòng chờ, để khách thấy có phản hồi trong lúc mô hình suy nghĩ (có thể vài giây).
    const mine = bubble("user", message);
    const waiting = bubble("bot", "Đang trả lời…");
    let failure = "Không gửi được, bạn kiểm tra mạng rồi thử lại.";
    try {
      const response = await fetch(endpoint, {
        method: "POST",
        // Token CSRF lấy từ thẻ meta; tên header nằm trong data-header (do layout.html đặt).
        headers: {"Content-Type": "application/json", Accept: "application/json", [token.dataset.header]: token.content},
        body: JSON.stringify({message})
      });
      const data = await response.json().catch(() => ({}));
      if (response.ok && Array.isArray(data.messages)) {
        // Thành công: bỏ hai bong bóng tạm, vẽ lại bằng dữ liệu chuẩn của server (kèm thẻ sản phẩm).
        mine.remove();
        waiting.remove();
        data.messages.forEach(show);
        return;
      }
      // Lỗi từ server: 403 là hết phiên/CSRF; còn lại dùng thông báo server gửi (hết lượt, trợ lý bận...).
      failure = response.status === 403 ? "Phiên làm việc đã hết, bạn tải lại trang rồi hỏi tiếp." : data.error || failure;
    } catch (ignored) {
      // giữ thông báo lỗi mạng
    } finally {
      busy = false;
      send.disabled = false;
      if (panel.hidden) setUnread(true);   // khung đang đóng mà có phản hồi/lỗi thì báo chấm đỏ
    }
    // Chỉ chạy khi thất bại (nhánh thành công đã return ở trên): hiện lỗi và trả câu hỏi lại ô nhập để gửi lại.
    waiting.textContent = failure;
    waiting.classList.add("chat-error");
    input.value = message;
  });

  // ---------- Khôi phục trạng thái khi vào trang ----------

  if (stored(OPEN_KEY) === "1") {
    setOpen(true, false);   // trang trước đang mở khung thì mở lại, không giành con trỏ
  } else {
    // Chưa lưu gì nghĩa là khách mới: coi lời chào là tin chưa đọc.
    setUnread(stored(UNREAD_KEY) !== "");
    if (!dot.hidden && !stored(GREETED_KEY)) {
      setTimeout(() => {
        if (!panel.hidden) return;
        teaser.hidden = false;
        store(GREETED_KEY, "1");
      }, 1200);   // chờ 1,2 giây rồi mới hiện lời chào nhỏ cho đỡ đột ngột
    }
  }
 });
})();
