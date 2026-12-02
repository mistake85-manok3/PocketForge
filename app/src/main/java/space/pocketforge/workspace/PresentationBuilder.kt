package space.pocketforge.workspace

/** Слайд презентации: заголовок, необязательный текст и тезисы. */
data class DeckSlide(
    val kicker: String,
    val heading: String,
    val text: String,
    val bullets: List<String>
)

/**
 * Собирает самодостаточную HTML-презентацию (один файл, стили внутри).
 * Чистая логика без Android — покрыта unit-тестами.
 */
object PresentationBuilder {
    const val MAX_SLIDES = 20
    const val MAX_BULLETS = 6
    const val MAX_HEADING = 160
    const val MAX_TEXT = 600
    const val MAX_BULLET = 260
    const val MAX_TITLE = 160

    fun build(title: String, subtitle: String, slides: List<DeckSlide>): String {
        val safeTitle = escape(title.trim().ifBlank { "Презентация" }.take(MAX_TITLE))
        val safeSubtitle = escape(subtitle.trim().take(MAX_TEXT))
        val prepared = slides.take(MAX_SLIDES)

        val body = buildString {
            append(slideTitle(safeTitle, safeSubtitle))
            prepared.forEach { append(slideContent(it)) }
            append(slideFinal(safeTitle))
        }

        return """
<!DOCTYPE html>
<html lang="ru">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>$safeTitle</title>
<style>
${STYLE.trim()}
</style>
</head>
<body>
<div class="deck" id="deck">
  <div class="bar" id="bar"></div>
$body
  <div class="nav" id="nav"><div></div><div></div></div>
  <div class="hint">свайп или стрелки</div>
  <div class="foot">
    <span class="brand">$safeTitle</span>
    <span class="dots" id="dots"></span>
  </div>
</div>
<script>
${SCRIPT.trim()}
</script>
</body>
</html>
        """.trimIndent()
    }

    private fun slideTitle(title: String, subtitle: String): String = buildString {
        append("  <section class=\"slide title active\">\n")
        append("    <div class=\"kicker\">${title}</div>\n")
        append("    <h1>${escape(shortTitle(title))}</h1>\n")
        if (subtitle.isNotBlank()) append("    <p class=\"lead\">$subtitle</p>\n")
        append("  </section>\n")
    }

    private fun slideContent(slide: DeckSlide): String = buildString {
        append("  <section class=\"slide\">\n")
        if (slide.kicker.isNotBlank()) append("    <div class=\"kicker\">${escape(slide.kicker.take(60))}</div>\n")
        append("    <h2>${escape(slide.heading.trim().take(MAX_HEADING))}</h2>\n")
        if (slide.text.isNotBlank()) append("    <p class=\"lead\">${escape(slide.text.take(MAX_TEXT))}</p>\n")
        val bullets = slide.bullets.map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_BULLETS)
        if (bullets.isNotEmpty()) {
            append("    <ul>\n")
            bullets.forEach { append("      <li>${escape(it.take(MAX_BULLET))}</li>\n") }
            append("    </ul>\n")
        }
        append("  </section>\n")
    }

    private fun slideFinal(title: String): String = buildString {
        append("  <section class=\"slide title\">\n")
        append("    <div class=\"kicker\">Финал</div>\n")
        append("    <h1>Спасибо<br>за внимание</h1>\n")
        append("    <p class=\"lead\">$title</p>\n")
        append("  </section>\n")
    }

    /** Заголовок слайда-обложки не должен разваливаться на десяток строк. */
    private fun shortTitle(title: String): String =
        if (title.length <= 60) title else title.take(57).trimEnd() + "…"

    fun escape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private val SCRIPT = """
const slides = Array.from(document.querySelectorAll('.slide'));
const dots = document.getElementById('dots');
const bar = document.getElementById('bar');
let index = 0;
slides.forEach((_, i) => {
  const d = document.createElement('span');
  d.className = 'dot' + (i === 0 ? ' on' : '');
  dots.appendChild(d);
});
function show(next) {
  index = Math.max(0, Math.min(slides.length - 1, next));
  slides.forEach((s, i) => s.classList.toggle('active', i === index));
  Array.from(dots.children).forEach((d, i) => d.className = 'dot' + (i === index ? ' on' : ''));
  bar.style.width = ((index + 1) / slides.length * 100) + '%';
  slides[index].scrollTop = 0;
}
document.addEventListener('keydown', (e) => {
  if (['ArrowRight', 'ArrowDown', 'PageDown', ' '].includes(e.key)) { e.preventDefault(); show(index + 1); }
  if (['ArrowLeft', 'ArrowUp', 'PageUp'].includes(e.key)) { e.preventDefault(); show(index - 1); }
});
let startX = null, startY = null;
document.addEventListener('touchstart', (e) => { startX = e.touches[0].clientX; startY = e.touches[0].clientY; }, {passive: true});
document.addEventListener('touchend', (e) => {
  if (startX === null) return;
  const dx = e.changedTouches[0].clientX - startX;
  const dy = e.changedTouches[0].clientY - startY;
  if (Math.abs(dx) > 45 && Math.abs(dx) > Math.abs(dy)) { show(index + (dx < 0 ? 1 : -1)); }
  startX = startY = null;
}, {passive: true});
document.getElementById('nav').addEventListener('click', (e) => {
  const rect = e.currentTarget.getBoundingClientRect();
  show(index + ((e.clientX - rect.left) > rect.width * 0.38 ? 1 : -1));
});
show(0);
    """

    private val STYLE = """
:root{--ink:#16241c;--muted:#5d6f63;--cream:#fdf3dc;--sand:#fce0a2;--green:#6d9f4b;--green-dark:#2f5233;--line:rgba(22,36,28,.12);--pad:clamp(22px,6vw,64px)}
*{box-sizing:border-box}
html,body{height:100%;margin:0}
body{font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,"Helvetica Neue",Arial,sans-serif;background:var(--cream);color:var(--ink);overflow:hidden;-webkit-tap-highlight-color:transparent}
.deck{position:relative;height:100%;width:100%}
.slide{position:absolute;inset:0;display:flex;flex-direction:column;justify-content:center;padding:var(--pad);padding-top:calc(var(--pad) + env(safe-area-inset-top));padding-bottom:calc(var(--pad) + 64px + env(safe-area-inset-bottom));opacity:0;transform:translateX(24px);transition:opacity .28s ease,transform .28s ease;pointer-events:none;overflow-y:auto}
.slide.active{opacity:1;transform:none;pointer-events:auto}
.slide.title{justify-content:center;text-align:left}
.kicker{display:inline-flex;align-items:center;gap:8px;font-size:13px;letter-spacing:.14em;text-transform:uppercase;color:var(--green-dark);font-weight:700;margin-bottom:18px}
.kicker::before{content:"";width:26px;height:3px;border-radius:2px;background:var(--green)}
h1{font-size:clamp(34px,9vw,64px);line-height:1.03;letter-spacing:-.02em;margin:0 0 18px}
h2{font-size:clamp(26px,6.4vw,44px);line-height:1.08;letter-spacing:-.015em;margin:0 0 22px}
p{font-size:clamp(16px,4.2vw,22px);line-height:1.45;color:var(--muted);margin:0 0 16px;max-width:22em}
.lead{font-size:clamp(18px,4.6vw,26px);color:var(--ink)}
ul{margin:0;padding:0;list-style:none;display:flex;flex-direction:column;gap:14px}
li{font-size:clamp(16px,4.2vw,21px);line-height:1.4;color:var(--ink);padding-left:34px;position:relative}
li::before{content:"";position:absolute;left:0;top:.45em;width:14px;height:14px;border-radius:50%;background:var(--sand);border:2px solid var(--green)}
.foot{position:absolute;left:var(--pad);right:var(--pad);bottom:calc(26px + env(safe-area-inset-bottom));display:flex;align-items:center;justify-content:space-between;font-size:13px;color:var(--muted)}
.foot .brand{font-weight:700;color:var(--green-dark);max-width:60%;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.dots{display:flex;gap:6px}
.dot{width:7px;height:7px;border-radius:50%;background:rgba(22,36,28,.18)}
.dot.on{background:var(--green);width:18px;border-radius:4px}
.bar{position:absolute;left:0;top:0;height:3px;background:var(--green);width:0;transition:width .28s ease;z-index:5}
.nav{position:absolute;inset:0;display:flex;z-index:3}
.nav div{flex:1;cursor:pointer}
.nav div:last-child{flex:1.6}
.hint{position:absolute;right:var(--pad);bottom:calc(58px + env(safe-area-inset-bottom));font-size:12px;color:var(--muted);opacity:.75;z-index:4}
    """
}
