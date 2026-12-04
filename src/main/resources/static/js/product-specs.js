// Form sản phẩm: chỉ hiện ô thông số của loại đang chọn.
// Ô của loại khác bị disabled nên không gửi lên server.
window.onPage(signal => {
  const select = document.querySelector("#categoryId");
  const groups = [...document.querySelectorAll("[data-spec-category]")];
  const empty = document.querySelector("[data-spec-empty]");
  const manufacturerField = document.querySelector("[data-manufacturer-url]");
  if (!select) return;

  function show() {
    const pcBuild = select.selectedOptions[0]?.dataset.pcBuild === "true";
    if (manufacturerField) {
      manufacturerField.hidden = pcBuild;
      manufacturerField.querySelector("input").disabled = pcBuild;
    }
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

  // Bộ PC: chọn linh kiện từ danh sách sản phẩm cùng loại (cửa sổ popup) thay vì gõ mã.
  // Ô ẩn componentProductCodes[...] vẫn giữ mã sản phẩm nên server xử lý như cũ.
  const picker = document.querySelector("[data-component-picker]");
  if (picker) {
    const options = {};
    document.querySelectorAll("[data-component-options] ul").forEach(list => {
      options[list.dataset.component] = [...list.children].map(item => ({code: item.dataset.code, name: item.textContent}));
    });
    const search = picker.querySelector("[data-picker-search]");
    const list = picker.querySelector("[data-picker-list]");
    const none = picker.querySelector("[data-picker-empty]");
    let current = null;   // ô linh kiện đang được chọn

    // Hiện tên sản phẩm đã chọn (hoặc "Chưa chọn sản phẩm"), đổi chữ nút Chọn/Đổi, hiện nút × khi đã chọn
    const refresh = box => {
      const code = box.querySelector("[data-component-code]").value;
      const found = (options[box.dataset.component] || []).find(option => option.code === code);
      const label = box.querySelector("[data-component-label]");
      label.textContent = code ? (found ? found.name : code) : "Chưa chọn sản phẩm";
      label.title = code;
      label.classList.toggle("is-empty", !code);
      box.querySelector("[data-pick-component]").textContent = code ? "Đổi" : "Chọn";
      box.querySelector("[data-clear-component]").hidden = !code;
    };

    // Vẽ danh sách theo từ khóa: mọi từ phải có trong tên hoặc mã
    const render = () => {
      const words = search.value.trim().toLowerCase().split(/\s+/).filter(Boolean);
      const shown = (options[current.dataset.component] || [])
        .filter(option => words.every(word => (option.name + " " + option.code).toLowerCase().includes(word)));
      list.replaceChildren(...shown.map(option => {
        const item = document.createElement("li");
        const button = document.createElement("button");
        button.type = "button";
        button.dataset.code = option.code;
        const name = document.createElement("span");
        name.textContent = option.name;
        const code = document.createElement("small");
        code.textContent = option.code;
        button.append(name, code);
        item.append(button);
        return item;
      }));
      none.hidden = shown.length > 0;
    };

    const specInputFor = box => box?.closest(".field")?.querySelector("input[name^='attributes[']") || null;

    document.querySelectorAll("[data-component-box]").forEach(box => {
      refresh(box);
      const specInput = specInputFor(box);
      specInput?.addEventListener("input", () => delete specInput.dataset.autoFilled);
      box.querySelector("[data-pick-component]").addEventListener("click", () => {
        current = box;
        search.value = "";
        render();
        picker.showModal();
        search.focus();
      });
      box.querySelector("[data-clear-component]").addEventListener("click", () => {
        box.querySelector("[data-component-code]").value = "";
        if (specInput?.dataset.autoFilled === "true") {
          specInput.value = "";
          delete specInput.dataset.autoFilled;
        }
        refresh(box);
      });
    });

    search.addEventListener("input", render);
    list.addEventListener("click", event => {
      const button = event.target.closest("button[data-code]");
      if (!button || !current) return;
      current.querySelector("[data-component-code]").value = button.dataset.code;
      const specInput = specInputFor(current);
      const pickedName = button.querySelector("span")?.textContent?.trim() || "";
      if (specInput && pickedName && (!specInput.value.trim() || specInput.dataset.autoFilled === "true")) {
        specInput.value = pickedName;
        specInput.dataset.autoFilled = "true";
      }
      refresh(current);
      picker.close();
    });
    picker.querySelector("[data-picker-close]").addEventListener("click", () => picker.close());
    picker.addEventListener("click", event => { if (event.target === picker) picker.close(); });   // bấm ra ngoài thì đóng
  }

  const upload = document.querySelector("#imageUpload");
  const preview = document.querySelector(".image-preview");
  let previewUrl = null;
  if (upload && preview) {
    upload.addEventListener("change", () => {
      const file = upload.files && upload.files[0];
      if (!file || !file.type.startsWith("image/")) return;
      if (previewUrl) URL.revokeObjectURL(previewUrl);
      previewUrl = URL.createObjectURL(file);
      const img = document.createElement("img");
      img.src = previewUrl;
      img.alt = "Xem trước ảnh mới";
      preview.replaceChildren(img);
    });
  }

  const galleryInput = document.querySelector("#galleryUploads");
  const galleryPreview = document.querySelector("[data-gallery-preview]");
  let galleryUrls = [];
  if (galleryInput && galleryPreview) {
    galleryInput.addEventListener("change", () => {
      galleryUrls.forEach(URL.revokeObjectURL);
      galleryUrls = [...galleryInput.files].filter(file => file.type.startsWith("image/")).map(file => URL.createObjectURL(file));
      galleryPreview.replaceChildren(...galleryUrls.map(url => {
        const img = document.createElement("img");
        img.src = url;
        img.alt = "Ảnh mới sẽ thêm";
        const item = document.createElement("li");
        item.append(img);
        return item;
      }));
      galleryPreview.hidden = !galleryUrls.length;
    });
  }
});
