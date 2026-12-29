/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.nextcloud.talk.utils.message

import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.MarkwonVisitor
import io.noties.markwon.core.CorePlugin
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.parser.Parser

/**
 * Shows anything that looks like an HTML tag, e.g. `<placeholder>`, as literal text. Markwon has no default renderer
 * for HTML nodes and silently omits them. HTML blocks are parsed as paragraphs, so markdown inside them still applies.
 */
class HtmlAsTextPlugin : AbstractMarkwonPlugin() {

    override fun configureParser(builder: Parser.Builder) {
        builder.enabledBlockTypes(CorePlugin.enabledBlockTypes() - HtmlBlock::class.java)
    }

    override fun configureVisitor(builder: MarkwonVisitor.Builder) {
        builder.on(HtmlInline::class.java) { visitor, htmlInline ->
            visitor.builder().append(htmlInline.literal)
        }
    }
}
