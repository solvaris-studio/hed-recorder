package app.hed.text

/** What the browser of the computer shows: plain HTML, a style sheet and a small script, all of it from the phone. */
internal object Page {
    fun code(w: Words, wrong: Boolean) = page(
        w,
        "<form method=\"post\" action=\"/code\">\n" +
            "<p><label for=\"code\">${text(w.code)}</label></p>\n" +
            "<p><input id=\"code\" name=\"code\" inputmode=\"numeric\" autocomplete=\"off\" maxlength=\"12\" dir=\"ltr\" required autofocus></p>\n" +
            (if (wrong) "<p role=\"alert\">${text(w.wrong)}</p>\n" else "") +
            "<p><button>${text(w.enter)}</button></p>\n</form>",
    )

    /**
     * The links are plain ones, into a tab of their own. A link that says `download` is not fetched at all once the owner clicked past
     * the warning about the certificate. The tab of a file closes by itself, and the tab of an answer like busy leaves this page as it was.
     */
    fun list(w: Words, all: List<Item>) = page(
        w,
        buildString {
            if (all.isEmpty()) append("<p>${text(w.empty)}</p>\n")
            else {
                append("<form method=\"post\" action=\"/zip\" target=\"_blank\">\n<ul>\n")
                all.forEachIndexed { n, i ->
                    append("<li><label><input type=\"checkbox\" name=\"id\" value=\"${text(i.id)}\"> <bdi id=\"n$n\">${text(i.name)}</bdi></label>")
                    append(" <a href=\"/r/${text(i.id)}\" target=\"_blank\" aria-describedby=\"n$n\">${text(w.download)}</a>")
                    append("<small><bdi>${text(i.about)}</bdi></small>")
                    if (i.cuts) append("<small>${text(w.cuts)}</small>")
                    if (i.hidden) append("<small>${text(w.hidden)}</small>")
                    append("</li>\n")
                }
                append("</ul>\n<p><button>${text(w.zip)}</button></p>\n</form>\n")
            }
            // The script takes its words from here, under the name of each answer.
            append("<section id=\"up\"")
            listOf("sending" to w.sending, "added" to w.added, "here" to w.here, "silent" to w.silent, "unreadable" to w.unreadable, "full" to w.full, "later" to w.later, "stopped" to w.stopped, "lost" to w.lost)
                .forEach { (name, word) -> append(" data-$name=\"${text(word)}\"") }
            append(">\n<p><label for=\"files\">${text(w.upload)}</label></p>\n<p><input id=\"files\" type=\"file\" multiple></p>\n<ul aria-live=\"polite\"></ul>\n</section>\n")
            append("<script src=\"/app.js\"></script>")
        },
    )

    /** A page that only says [what]. */
    fun note(w: Words, what: String) = page(w, "<p role=\"alert\">${text(what)}</p>")

    private fun page(w: Words, body: String) = "<!doctype html>\n<html lang=\"${text(w.lang)}\" dir=\"${if (w.rtl) "rtl" else "ltr"}\">\n<head>\n<meta charset=\"utf-8\">\n" +
        "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n<title>${text(w.title)}</title>\n<link rel=\"icon\" href=\"data:,\">\n<link rel=\"stylesheet\" href=\"/app.css\">\n" +
        "</head>\n<body>\n<h1>${text(w.title)}</h1>\n$body\n</body>\n</html>\n"

    /** A title, a name or a word, never markup. */
    private fun text(s: String) = buildString {
        for (c in s) when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&#39;")
            else -> append(c)
        }
    }

    /** One file after another, the way the phone takes them. */
    const val SCRIPT = """'use strict';
var box = document.getElementById('up');
var input = box.querySelector('input');
var queue = Promise.resolve();
var left = 0;
function again(ms, file) {
  return new Promise(function (go) { setTimeout(go, ms); }).then(function () { return send(file); });
}
// Asked first, in a few bytes: a file that is sent while the phone is busy for long is sent for nothing.
function send(file) {
  return fetch('/turn')
    .then(function (answer) { return answer.text(); })
    .then(function (word) { return word === 'busy' ? again(3000, file) : post(file); });
}
function post(file) {
  var name = '';
  try { name = encodeURIComponent(file.name); } catch (e) {}
  return fetch('/up', {method: 'POST', headers: {'X-Name': name, 'X-Changed': String(file.lastModified)}, body: file})
    .then(function (answer) { return answer.text(); })
    .then(function (word) {
      // Another transfer got in between, and the phone was busy for longer than it waits: the same file again, and those after it stay behind it.
      return word === 'busy' ? again(5000, file) : word;
    });
}
function add(files) {
  Array.from(files).forEach(function (file) {
    var row = box.querySelector('ul').appendChild(document.createElement('li'));
    row.appendChild(document.createElement('bdi')).textContent = file.name;
    var state = row.appendChild(document.createElement('small'));
    state.textContent = box.dataset.sending;
    left++;
    queue = queue.then(function () {
      return send(file)
        .then(function (word) { state.textContent = box.dataset[word] || box.dataset.lost; })
        .catch(function () { state.textContent = box.dataset.lost; })
        .then(function () { left--; });
    });
  });
}
input.addEventListener('change', function () { add(input.files); input.value = ''; });
// A file dropped beside the button would open in this tab, and leaving the page ends what is sent and what waits.
['dragover', 'drop'].forEach(function (kind) {
  document.addEventListener(kind, function (e) {
    if (e.target === input) return; // the button takes it by itself
    e.preventDefault();
    if (kind === 'drop') add(e.dataTransfer.files);
  });
});
window.addEventListener('beforeunload', function (e) {
  if (left) { e.preventDefault(); e.returnValue = ''; }
});
"""

    const val STYLE = """:root { color-scheme: light dark; }
body { font: 1rem/1.5 system-ui, sans-serif; max-width: 44rem; margin: 2rem auto; padding: 0 1rem; }
h1 { font-size: 1.4rem; }
ul { list-style: none; padding: 0; }
li { padding: .6rem 0; border-bottom: 1px solid #8884; overflow-wrap: anywhere; }
a { margin-inline-start: 1rem; }
small { display: block; opacity: .75; }
input, button { font: inherit; }
button { padding: .4rem 1rem; }
#code { font-size: 1.8rem; letter-spacing: .2em; width: 8em; text-align: center; }
"""
}
