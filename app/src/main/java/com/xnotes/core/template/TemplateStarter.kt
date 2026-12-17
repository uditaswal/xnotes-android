package com.xnotes.core.template

/** Small, editable examples for a new template. Lengths in the format are in millimetres. */
object TemplateStarter {
    enum class Pattern { BLANK, RULED, GRID, DOTS }

    fun json(kind: TemplateKind, pattern: Pattern): String {
        val items = when (pattern) {
            Pattern.BLANK -> ""
            Pattern.RULED -> """{ "type": "repeat", "axis": "y", "period": "spacing", "extend": true,
      "children": [{ "type": "hline", "y": 0 }] }"""
            Pattern.GRID -> """{ "type": "repeat", "axis": "y", "period": "spacing", "extend": true,
      "children": [{ "type": "hline", "y": 0 }] },
    { "type": "repeat", "axis": "x", "period": "spacing", "extend": true,
      "children": [{ "type": "vline", "x": 0 }] }"""
            Pattern.DOTS -> """{ "type": "repeat", "axis": "xy", "period": "spacing", "extend": true,
      "children": [{ "type": "dot", "r": "0.35mm" }] }"""
        }
        val params = if (pattern == Pattern.BLANK) "" else """
  "params": { "spacing": { "type": "length", "default": "8mm", "min": "2mm", "max": "30mm",
    "label": "Spacing", "role": "spacing" } },
  "strokeWidth": "0.25mm","""
        val type = if (kind == TemplateKind.COVER) "cover" else "page"
        return """{
  "xtemplate": 1,
  "name": "My template",
  "kind": "$type",$params
  "items": [$items]
}"""
    }
}
