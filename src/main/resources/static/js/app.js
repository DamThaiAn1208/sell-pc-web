// Money inputs show "5.490.000" but submit plain digits; VND has no minor unit.
const moneyDigits = text => text.replace(/\D/g, "");
const groupMoney = text => moneyDigits(text).replace(/^0+(?=\d)/, "").replace(/\B(?=(\d{3})+(?!\d))/g, ".");
// shortcut: a stored fraction (1000.50) is dropped on load; keep decimals if a non-VND currency is ever needed.
document.querySelectorAll("[data-money]").forEach(input => input.value = groupMoney(input.value.replace(/\.\d{1,2}$/, "")));
document.addEventListener("input", event => {
  const input = event.target;
  if (!input.matches("[data-money]")) return;
  const digitsAfterCaret = moneyDigits(input.value.slice(input.selectionStart)).length;
  input.value = groupMoney(input.value);
  let caret = input.value.length;
  for (let seen = 0; caret > 0 && seen < digitsAfterCaret; caret--) if (input.value[caret - 1] !== ".") seen++;
  // Stay left of a separator, or Backspace would only delete a dot that gets re-inserted (Delete is the mirror case).
  if (event.inputType !== "deleteContentForward" && input.value[caret - 1] === ".") caret--;
  input.setSelectionRange(caret, caret);
});
document.addEventListener("formdata", event => event.target.querySelectorAll("[data-money][name]").forEach(input => event.formData.set(input.name, moneyDigits(input.value))));
document.querySelectorAll(".notice-close").forEach(button => button.addEventListener("click", () => button.closest(".notice").remove()));
document.querySelectorAll("[data-page]").forEach(link => { const url = new URL(window.location.href); url.searchParams.set("page", link.dataset.page); link.href = url.pathname + url.search; });
document.querySelectorAll("[data-quantity]").forEach(control => {
  const input = control.querySelector("input[type=number]");
  control.querySelectorAll("button[data-step]").forEach(button => button.addEventListener("click", () => {
    const min = Number(input.min || 1), max = Number(input.max || 999);
    input.value = Math.max(min, Math.min(max, Number(input.value || min) + Number(button.dataset.step)));
    input.dispatchEvent(new Event("change", {bubbles:true}));
    if (control.dataset.autosubmit === "true") control.closest("form").requestSubmit();
  }));
});
document.querySelectorAll("[data-password-toggle]").forEach(button => button.addEventListener("click", () => { const input = document.getElementById(button.dataset.passwordToggle); const visible = input.type === "password"; input.type = visible ? "text" : "password"; button.textContent = visible ? "Ẩn" : "Hiện"; button.setAttribute("aria-pressed", String(visible)); }));
document.querySelectorAll("[data-gallery-src]").forEach(button => button.addEventListener("click", () => { const image = document.querySelector("[data-main-image]"); if (image) image.src = button.dataset.gallerySrc; }));
const paymentChoices = document.querySelectorAll('input[name="paymentMethod"]');
const updatePayment = () => { const selected = document.querySelector('input[name="paymentMethod"]:checked'); document.querySelectorAll("[data-bank-info]").forEach(box => box.hidden = !selected || selected.value !== "BANK_TRANSFER"); };
paymentChoices.forEach(input => input.addEventListener("change", updatePayment)); updatePayment();
document.querySelectorAll("[data-toggle-sidebar]").forEach(button => button.addEventListener("click", () => { const sidebar = document.getElementById("admin-sidebar"); const open = sidebar.classList.toggle("is-open"); button.setAttribute("aria-expanded", String(open)); }));
document.addEventListener("click", event => { const sidebar = document.getElementById("admin-sidebar"); if (sidebar && sidebar.classList.contains("is-open") && !sidebar.contains(event.target) && !event.target.closest("[data-toggle-sidebar]")) { sidebar.classList.remove("is-open"); document.querySelector("[data-toggle-sidebar]")?.setAttribute("aria-expanded", "false"); } });
document.querySelectorAll("form[data-confirm]").forEach(form => form.addEventListener("submit", event => {
  if (form.dataset.confirmed === "true") return;
  event.preventDefault();
  const dialog = document.createElement("dialog"); dialog.className = "modal";
  const heading = document.createElement("h3"); heading.textContent = form.dataset.confirmTitle || "Xác nhận thao tác";
  const text = document.createElement("p"); text.textContent = form.dataset.confirm;
  const actions = document.createElement("div"); actions.className = "row";
  const cancel = document.createElement("button"); cancel.type = "button"; cancel.className = "btn btn-secondary"; cancel.textContent = "Quay lại";
  const confirm = document.createElement("button"); confirm.type = "button"; confirm.className = "btn btn-danger"; confirm.textContent = "Xác nhận";
  cancel.addEventListener("click", () => dialog.close());
  confirm.addEventListener("click", () => { dialog.close(); form.dataset.confirmed = "true"; form.requestSubmit(event.submitter); });
  dialog.addEventListener("close", () => dialog.remove());
  actions.append(cancel, confirm); dialog.append(heading,text,actions); document.body.append(dialog); dialog.showModal();
}));
const receiptBody = document.querySelector("[data-receipt-lines]");
const receiptTemplate = document.querySelector("#receipt-line-template");
if (receiptBody && receiptTemplate) {
  const reindex = () => { receiptBody.querySelectorAll("tr").forEach((row, index) => row.querySelectorAll("[data-field]").forEach(input => input.name = "lines[" + index + "]." + input.dataset.field)); updateTotal(); };
  const updateTotal = () => { let total = 0; receiptBody.querySelectorAll("tr").forEach(row => { const qty = Number(row.querySelector('[data-field="quantity"]').value || 0), cost = Number(moneyDigits(row.querySelector('[data-field="unitCost"]').value)); total += qty * cost; const display = row.querySelector("[data-line-total]"); if (display) display.textContent = new Intl.NumberFormat("vi-VN", {style:"currency",currency:"VND"}).format(qty * cost); }); const display = document.querySelector("[data-receipt-total]"); if (display) display.textContent = new Intl.NumberFormat("vi-VN", {style:"currency",currency:"VND"}).format(total); };
  document.querySelector("[data-add-receipt-line]")?.addEventListener("click", () => { if (receiptBody.children.length >= 100) return; receiptBody.append(receiptTemplate.content.cloneNode(true)); reindex(); });
  receiptBody.addEventListener("click", event => { const button = event.target.closest("[data-remove-receipt-line]"); if (button && receiptBody.children.length > 1) { button.closest("tr").remove(); reindex(); } });
  receiptBody.addEventListener("input", updateTotal); reindex();
}
// Revenue charts open on the newest period instead of the oldest.
document.querySelectorAll(".chart").forEach(chart => chart.scrollLeft = chart.scrollWidth);
const mega = document.querySelector(".mega");
if (mega) {
  mega.querySelectorAll(".mega-toggle").forEach(button => button.addEventListener("click", () => button.setAttribute("aria-expanded", String(button.closest(".mega-group").classList.toggle("is-open")))));
  document.addEventListener("click", event => { if (!mega.contains(event.target)) mega.open = false; });
  document.addEventListener("keydown", event => { if (event.key === "Escape" && mega.open) { mega.open = false; mega.querySelector("summary").focus(); } });
}
document.querySelectorAll(".filter-disclosure").forEach(panel => { if (window.matchMedia("(max-width: 640px)").matches) panel.removeAttribute("open"); });

// Helper function to show Toastify notifications
window.showToast = function(message, type = "success") {
  if (typeof Toastify === "undefined") {
    console.log(message);
    return;
  }
  const icons = {
    success: "✓ ",
    error: "✕ ",
    info: "ℹ "
  };
  Toastify({
    text: (icons[type] || "") + message,
    duration: 3500,
    close: true,
    gravity: "top",
    position: "right",
    stopOnFocus: true,
    className: "toast-" + (type || "success"),
  }).showToast();
};

// Auto-trigger Toastify for Spring Flash messages (redirect.addFlashAttribute)
document.addEventListener("DOMContentLoaded", () => {
  document.querySelectorAll(".flash-area .notice-success span").forEach(el => {
    const text = el.textContent?.trim();
    if (text) window.showToast(text, "success");
  });
  document.querySelectorAll(".flash-area .notice-error span").forEach(el => {
    const text = el.textContent?.trim();
    if (text) window.showToast(text, "error");
  });
});
