// Form sản phẩm: chỉ hiện ô thông số của loại đang chọn.
// Ô của loại khác bị disabled nên không gửi lên server.
(() => {
  const select = document.querySelector("#categoryId");
  const groups = [...document.querySelectorAll("[data-spec-category]")];
  const empty = document.querySelector("[data-spec-empty]");
  if (!select) return;

  function show() {
    let found = false;
    groups.forEach(group => {
      const active = group.dataset.specCategory === select.value;
      group.hidden = !active;
      group.querySelectorAll("input").forEach(input => input.disabled = !active);
      found = found || active;
    });
    if (empty) {
      empty.hidden = found;
      empty.textContent = select.value ? "Loại này chưa khai báo thông số riêng." : "Chọn loại sản phẩm để nhập thông số.";
    }
  }

  select.addEventListener("change", show);
  show();
})();
