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
