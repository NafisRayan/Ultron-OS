// Compose 1.13.0 can ask the browser to select text past the end of a field (DomInputStrategy.kt does not
// check the offsets). The browser then throws, and that one error stops the whole page. Keep them inside.
(() => {
  const select = Selection.prototype.setBaseAndExtent;
  const inside = (node, at) => Math.min(at, node.nodeType === Node.ELEMENT_NODE ? node.childNodes.length : node.length ?? at);
  Selection.prototype.setBaseAndExtent = function (from, start, to, end) {
    return select.call(this, from, inside(from, start), to, inside(to, end));
  };
})();
