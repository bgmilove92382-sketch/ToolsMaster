html_path = "app/src/main/assets/index.html"
html = open(html_path, "r", encoding="utf-8").read()

# 1. Replace old dark CSS block with high-specificity html.tm-dark / body.tm-dark rules
old_dark_start = "  body.tm-dark {"
old_dark_end = "  body.tm-dark .nav-btn.active, body.tm-dark .tab-btn.active {\n    background: #1e293b !important;\n    color: #60a5fa !important;\n  }\n</style>"

new_dark_css = """  html.tm-dark,
  html.tm-dark body,
  body.tm-dark {
    --bg: #070b14 !important;
    --surface: #0f172a !important;
    --card: #0f172a !important;
    --border: #1e293b !important;
    --text: #f8fafc !important;
    --muted: #94a3b8 !important;
    background: #070b14 !important;
    background-color: #070b14 !important;
    color: #f8fafc !important;
  }
  html.tm-dark main,
  html.tm-dark .wrap,
  html.tm-dark .container,
  html.tm-dark .page {
    background: transparent !important;
  }
  html.tm-dark header,
  html.tm-dark .topbar,
  html.tm-dark .hero,
  html.tm-dark .card,
  html.tm-dark .nav,
  html.tm-dark .bottom-nav,
  html.tm-dark .tabs,
  html.tm-dark .module-card,
  html.tm-dark .stat-box,
  html.tm-dark .pill-row,
  html.tm-dark .setting-row,
  html.tm-dark .shizuku-row,
  html.tm-dark .status-pill {
    background: #0f172a !important;
    background-color: #0f172a !important;
    border-color: #1e293b !important;
    color: #f8fafc !important;
    box-shadow: 0 6px 20px rgba(0, 0, 0, 0.45) !important;
  }
  html.tm-dark [style*="background:#fff"],
  html.tm-dark [style*="background: #fff"],
  html.tm-dark [style*="background:#ffffff"],
  html.tm-dark [style*="background: #ffffff"],
  html.tm-dark [style*="background:#f8fafc"],
  html.tm-dark [style*="background: #f8fafc"] {
    background: #131c31 !important;
    background-color: #131c31 !important;
    border-color: #26344d !important;
    color: #f8fafc !important;
  }
  html.tm-dark h1, html.tm-dark h2, html.tm-dark h3, html.tm-dark strong, html.tm-dark .title {
    color: #f8fafc !important;
  }
  html.tm-dark p, html.tm-dark small, html.tm-dark .muted, html.tm-dark .footer, html.tm-dark span {
    color: #cbd5e1 !important;
  }
  html.tm-dark input, html.tm-dark select, html.tm-dark textarea {
    background: #131c31 !important;
    color: #f8fafc !important;
    border-color: #334155 !important;
  }
  html.tm-dark .tag {
    background: #1e293b !important;
    color: #93c5fd !important;
    border-color: #334155 !important;
  }
  html.tm-dark .nav-btn, html.tm-dark .tab-btn, html.tm-dark nav button, html.tm-dark nav a {
    color: #94a3b8 !important;
  }
  html.tm-dark .nav-btn.active, html.tm-dark .tab-btn.active, html.tm-dark nav .active {
    background: #1e293b !important;
    color: #60a5fa !important;
  }
</style>"""

assert old_dark_start in html and old_dark_end in html, "Old dark CSS block not found"
s_idx = html.index(old_dark_start)
e_idx = html.index(old_dark_end) + len(old_dark_end)
html = html[:s_idx] + new_dark_css + html[e_idx:]

# 2. Toggle tm-dark on BOTH document.documentElement (<html>) and document.body
old_fn = '    document.body.classList.toggle("tm-dark", isDark);'
new_fn = '''    document.documentElement.classList.toggle("tm-dark", isDark);
    if (document.body) document.body.classList.toggle("tm-dark", isDark);'''
assert old_fn in html, "tmSetAppTheme toggle line not found"
html = html.replace(old_fn, new_fn, 1)

open(html_path, "w", encoding="utf-8").write(html)
print("Fixed Dark Theme override on html + body + inline cards!")
