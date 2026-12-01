// Chat box tư vấn: chỉ hiện ở các trang cửa hàng (có footer). Mọi nội dung được gán bằng textContent.
(() => {
  const token = document.querySelector('meta[name="chat-csrf"]');
  if (!token || !document.querySelector(".site-footer")) return;
  const base = new URL(document.currentScript.src).pathname.replace(/js\/chat\.js$/, "");
  const endpoint = base + "api/chat";
  const OPEN_KEY = "pcspace-chat-open";

  const element = (tag, className, text) => {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined) node.textContent = text;
    return node;
  };
  const remember = open => { try { sessionStorage.setItem(OPEN_KEY, open ? "1" : ""); } catch (ignored) { /* chế độ riêng tư */ } };
  const wasOpen = () => { try { return sessionStorage.getItem(OPEN_KEY) === "1"; } catch (ignored) { return false; } };

  const toggle = element("button", "chat-toggle", "Tư vấn AI");
  toggle.type = "button";
  toggle.setAttribute("aria-expanded", "false");
  toggle.setAttribute("aria-controls", "chat-panel");

  const panel = element("section", "chat-panel");
  panel.id = "chat-panel";
  panel.hidden = true;
  panel.setAttribute("aria-label", "Trợ lý tư vấn");
  const head = element("div", "chat-head");
  const closeButton = element("button", "chat-close", "×");
  closeButton.type = "button";
  closeButton.setAttribute("aria-label", "Đóng khung chat");
  head.append(element("strong", "", "Trợ lý PCSPACE"), closeButton);
  const log = element("div", "chat-log");
  log.setAttribute("role", "log");
  log.setAttribute("aria-live", "polite");
  const form = element("form", "chat-form");
  const input = element("input");
  input.type = "text";
  input.maxLength = 500;
  input.placeholder = "Bạn cần tư vấn gì?";
  input.autocomplete = "off";
  input.setAttribute("aria-label", "Câu hỏi cho trợ lý");
  const send = element("button", "chat-send", "Gửi");
  send.type = "submit";
  form.append(input, send);
  panel.append(head, log, element("p", "chat-note", "AI có thể trả lời sai. Đừng nhập số điện thoại, địa chỉ hay mật khẩu."), form);
  document.body.append(toggle, panel);
  document.body.classList.add("has-chat");

  const scrollDown = () => { log.scrollTop = log.scrollHeight; };
  const bubble = (kind, text) => {
    const node = element("p", "chat-message chat-" + kind, text);
    log.append(node);
    scrollDown();
    return node;
  };
  const card = product => {
    const link = element("a", "chat-product");
    link.href = base + "products/" + product.id;
    const image = new Image(48, 48);
    image.src = product.imageUrl || base + "images/product-pc.svg";
    image.alt = "";
    const info = element("span", "chat-product-info");
    info.append(element("span", "chat-product-name", product.name),
      element("span", "chat-product-price", product.price + (product.inStock ? "" : " · Hết hàng")));
    link.append(image, info);
    return link;
  };
  const show = entry => {
    bubble(entry.role === "user" ? "user" : "bot", entry.text);
    (entry.products || []).forEach(product => log.append(card(product)));
    scrollDown();
  };

  let loaded = false, busy = false;
  const load = async () => {
    if (loaded) return;
    loaded = true;
    bubble("bot", "Chào bạn! Hãy cho mình biết nhu cầu và ngân sách, ví dụ: “card chơi game dưới 10 triệu”.");
    try {
      const response = await fetch(endpoint, {headers: {Accept: "application/json"}});
      if (response.ok) (await response.json()).messages.forEach(show);
    } catch (ignored) { /* không tải được lịch sử thì bắt đầu hội thoại mới */ }
  };

  const setOpen = (open, focus) => {
    panel.hidden = !open;
    toggle.hidden = open;
    toggle.setAttribute("aria-expanded", String(open));
    remember(open);
    if (open) load();
    if (focus) (open ? input : toggle).focus();
    if (open) scrollDown();
  };
  toggle.addEventListener("click", () => setOpen(true, true));
  closeButton.addEventListener("click", () => setOpen(false, true));
  panel.addEventListener("keydown", event => { if (event.key === "Escape") setOpen(false, true); });

  form.addEventListener("submit", async event => {
    event.preventDefault();
    const message = input.value.trim();
    if (!message || busy) return;
    busy = true;
    send.disabled = true;
    input.value = "";
    const mine = bubble("user", message);
    const waiting = bubble("bot", "Đang trả lời…");
    let failure = "Không gửi được, bạn kiểm tra mạng rồi thử lại.";
    try {
      const response = await fetch(endpoint, {
        method: "POST",
        headers: {"Content-Type": "application/json", Accept: "application/json", [token.dataset.header]: token.content},
        body: JSON.stringify({message})
      });
      const data = await response.json().catch(() => ({}));
      if (response.ok && Array.isArray(data.messages)) {
        mine.remove();
        waiting.remove();
        data.messages.forEach(show);
        return;
      }
      failure = response.status === 403 ? "Phiên làm việc đã hết, bạn tải lại trang rồi hỏi tiếp." : data.error || failure;
    } catch (ignored) {
      // giữ thông báo lỗi mạng
    } finally {
      busy = false;
      send.disabled = false;
    }
    waiting.textContent = failure;
    waiting.classList.add("chat-error");
    input.value = message;
  });

  if (wasOpen()) setOpen(true, false);
})();
