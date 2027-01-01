package com.jithintm.sift.data

import android.content.Context
import com.jithintm.sift.core.Word
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.InputStream

class PasswordNeeded : Exception()

object PdfReader {
    /** The words of every page with their positions. */
    fun words(context: Context, input: InputStream, password: String): List<List<Word>> {
        PDFBoxResourceLoader.init(context.applicationContext)
        val document = try {
            PDDocument.load(input, password)
        } catch (e: InvalidPasswordException) {
            throw PasswordNeeded()
        }
        return document.use { doc ->
            val pages = mutableListOf<List<Word>>()
            var current = mutableListOf<Word>()
            val stripper = object : PDFTextStripper() {
                override fun writeString(text: String, positions: MutableList<TextPosition>) {
                    val run = mutableListOf<TextPosition>()
                    fun flush() {
                        if (run.isEmpty()) return
                        val a = run.first()
                        val b = run.last()
                        current.add(Word(run.joinToString("") { it.unicode }, a.xDirAdj, a.yDirAdj, b.xDirAdj + b.widthDirAdj))
                        run.clear()
                    }
                    for (p in positions) {
                        val last = run.lastOrNull()
                        if (p.unicode.isBlank()) { flush(); continue }
                        if (last != null && p.xDirAdj - (last.xDirAdj + last.widthDirAdj) > last.widthOfSpace * 0.5f) flush()
                        run.add(p)
                    }
                    flush()
                }
            }
            stripper.sortByPosition = true
            for (page in 1..doc.numberOfPages) {
                current = mutableListOf()
                stripper.startPage = page
                stripper.endPage = page
                stripper.getText(doc)
                pages.add(current)
            }
            pages
        }
    }
}
