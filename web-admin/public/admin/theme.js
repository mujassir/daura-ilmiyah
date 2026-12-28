// Before the page is drawn, so that it does not flash in the other colours.
try {
  const saved = localStorage.getItem("quiz.theme");
  if (saved === "light" || saved === "dark") document.documentElement.setAttribute("data-theme", saved);
} catch { /* storage unavailable */ }
