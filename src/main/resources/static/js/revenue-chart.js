// Biểu đồ doanh thu ở trang tổng quan: 3 kiểu, đổi bằng nút bấm.
// Số liệu lấy từ các cột do server dựng sẵn; nếu không chạy JavaScript thì vẫn thấy biểu đồ cột cũ.
window.onPage(signal => {
  const root = document.querySelector("[data-revenue-chart]");
  if (!root) return;
  const rows = [...root.querySelectorAll(".chart-column")].map(column => ({
    label: column.dataset.label,
    value: Number(column.dataset.value),
    money: column.querySelector(".chart-value").textContent.trim()
  }));
  const buttons = [...document.querySelectorAll("[data-chart-type]")];
  if (!rows.length || !buttons.length) return;

  const STORAGE_KEY = "pcspace.revenueChart";
  const max = Math.max(...rows.map(r => r.value), 1);
  const average = rows.reduce((sum, r) => sum + r.value, 0) / rows.length;
  const decimal = new Intl.NumberFormat("vi-VN", { maximumFractionDigits: 1 });
  const short = v => v >= 1e9 ? decimal.format(v / 1e9) + " tỷ" : v >= 1e6 ? decimal.format(v / 1e6) + " tr" : decimal.format(v);
  const day = label => label.replace(/\/\d{4}$/, "");

  let svg;
  const add = (tag, attributes, text, parent = svg) => {
    const node = document.createElementNS("http://www.w3.org/2000/svg", tag);
    Object.entries(attributes).forEach(([key, value]) => node.setAttribute(key, value));
    if (text !== undefined) node.textContent = text;
    parent.appendChild(node);
    return node;
  };
  const tooltip = (node, row) => add("title", {}, `${row.label}: ${row.money}`, node);

  // Biểu đồ vùng và biểu đồ cột dùng chung trục ngang
  function vertical(type, width, height) {
    const top = 24, bottom = height - 26, step = width / rows.length;
    const x = i => step * i + step / 2;
    const y = v => bottom - (v / max) * (bottom - top);
    add("line", { x1: 0, x2: width, y1: bottom, y2: bottom, class: "rc-axis" });

    if (type === "area") {
      const line = rows.map((r, i) => `${x(i)},${y(r.value)}`).join(" L");
      add("path", { d: `M${x(0)},${bottom} L${line} L${x(rows.length - 1)},${bottom} Z`, class: "rc-fill" });
      add("path", { d: `M${line}`, class: "rc-line" });
    }

    rows.forEach((row, i) => {
      if (type === "area") {
        tooltip(add("circle", { cx: x(i), cy: y(row.value), r: 5, class: "rc-dot" }), row);
      } else {
        const barWidth = Math.min(44, step * 0.6);
        const barHeight = Math.max(3, bottom - y(row.value));
        const best = row.value === max ? " rc-best" : "";
        tooltip(add("rect", { x: x(i) - barWidth / 2, y: bottom - barHeight, width: barWidth, height: barHeight, rx: 5, class: "rc-bar" + best }), row);
      }
      add("text", { x: x(i), y: y(row.value) - 9, class: "rc-value" }, short(row.value));
      add("text", { x: x(i), y: height - 8, class: "rc-label" }, day(row.label));
    });

    if (type === "column") {
      add("line", { x1: 0, x2: width, y1: y(average), y2: y(average), class: "rc-average" });
      add("text", { x: width, y: 12, class: "rc-label rc-end" }, `- - Trung bình: ${short(average)}`);
    }
  }

  // Thanh ngang: ngày ở bên trái, số tiền ở cuối thanh
  function horizontal(width, height) {
    const left = 48, right = 66, rowHeight = height / rows.length;
    rows.forEach((row, i) => {
      const middle = rowHeight * i + rowHeight / 2;
      const barWidth = Math.max(3, (row.value / max) * (width - left - right));
      const best = row.value === max ? " rc-best" : "";
      add("text", { x: 0, y: middle + 4, class: "rc-label rc-start" }, day(row.label));
      tooltip(add("rect", { x: left, y: middle - 9, width: barWidth, height: 18, rx: 4, class: "rc-bar" + best }), row);
      add("text", { x: left + barWidth + 8, y: middle + 4, class: "rc-value rc-start" }, short(row.value));
    });
  }

  let current = "area";
  try {
    const saved = localStorage.getItem(STORAGE_KEY);
    if (buttons.some(b => b.dataset.chartType === saved)) current = saved;
  } catch (e) { /* trình duyệt chặn lưu thì dùng mặc định */ }

  function draw() {
    const width = Math.max(root.clientWidth, 320), height = 240;
    root.textContent = "";
    root.classList.add("chart-svg");
    svg = add("svg", { width, height, viewBox: `0 0 ${width} ${height}`, role: "img",
      "aria-label": "Doanh thu 7 ngày: " + rows.map(r => `${r.label} ${r.money}`).join(", ") }, undefined, root);
    if (current === "bar") horizontal(width, height); else vertical(current, width, height);
    buttons.forEach(b => b.setAttribute("aria-pressed", String(b.dataset.chartType === current)));
  }

  buttons.forEach(button => button.addEventListener("click", () => {
    current = button.dataset.chartType;
    try { localStorage.setItem(STORAGE_KEY, current); } catch (e) { /* bỏ qua */ }
    draw();
  }));
  document.querySelector("[data-chart-toggle]").hidden = false;
  draw();
  let drawnWidth = root.clientWidth;
  const chartSize = new ResizeObserver(() => {
    if (root.clientWidth !== drawnWidth) { drawnWidth = root.clientWidth; draw(); }
  });
  chartSize.observe(root);
  signal.addEventListener("abort", () => chartSize.disconnect());
});
