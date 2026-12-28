package com.prempoddar.oaf.format

import androidx.annotation.StringRes
import com.prempoddar.oaf.R

/** What a file really is, which decides how OAF opens it. */
enum class FileKind(val family: Family, val label: String, @StringRes val labelRes: Int) {
    PDF(Family.DOCUMENT, "PDF", R.string.core_kind_pdf),
    DOCX(Family.DOCUMENT, "Word document", R.string.core_kind_docx),
    DOC(Family.DOCUMENT, "Word 97–2003 document", R.string.core_kind_doc),
    ODT(Family.DOCUMENT, "OpenDocument text", R.string.core_kind_odt),
    RTF(Family.DOCUMENT, "Rich text", R.string.core_kind_rtf),
    EPUB(Family.DOCUMENT, "E-book", R.string.core_kind_epub),
    XLSX(Family.SHEET, "Excel workbook", R.string.core_kind_xlsx),
    XLS(Family.SHEET, "Excel 97–2003 workbook", R.string.core_kind_xls),
    ODS(Family.SHEET, "OpenDocument spreadsheet", R.string.core_kind_ods),
    CSV(Family.SHEET, "CSV", R.string.core_kind_csv),
    TSV(Family.SHEET, "Tab-separated values", R.string.core_kind_tsv),
    PPTX(Family.SLIDES, "PowerPoint", R.string.core_kind_pptx),
    PPT(Family.SLIDES, "PowerPoint 97–2003", R.string.core_kind_ppt),
    ODP(Family.SLIDES, "OpenDocument presentation", R.string.core_kind_odp),
    MARKDOWN(Family.TEXT, "Markdown", R.string.core_kind_markdown),
    HTML(Family.TEXT, "HTML", R.string.core_kind_html),
    JSON(Family.TEXT, "JSON", R.string.core_kind_json),
    XML(Family.TEXT, "XML", R.string.core_kind_xml),
    YAML(Family.TEXT, "YAML", R.string.core_kind_yaml),
    CODE(Family.TEXT, "Source code", R.string.core_kind_code),
    TEXT(Family.TEXT, "Text", R.string.core_kind_text),
    IMAGE(Family.IMAGE, "Image", R.string.core_kind_image),
    SVG(Family.IMAGE, "SVG image", R.string.core_kind_svg),
    AUDIO(Family.MEDIA, "Audio", R.string.core_kind_audio),
    VIDEO(Family.MEDIA, "Video", R.string.core_kind_video),
    ZIP(Family.ARCHIVE, "ZIP archive", R.string.core_kind_zip),
    SEVEN_Z(Family.ARCHIVE, "7z archive", R.string.core_kind_seven_z),
    TAR(Family.ARCHIVE, "TAR archive", R.string.core_kind_tar),
    GZIP(Family.ARCHIVE, "GZip file", R.string.core_kind_gzip),
    BZIP2(Family.ARCHIVE, "BZip2 file", R.string.core_kind_bzip2),
    XZ(Family.ARCHIVE, "XZ file", R.string.core_kind_xz),
    RAR(Family.ARCHIVE, "RAR archive", R.string.core_kind_rar),
    APK(Family.OTHER, "Android app", R.string.core_kind_apk),
    FONT(Family.OTHER, "Font", R.string.core_kind_font),
    UNKNOWN(Family.OTHER, "File", R.string.core_kind_unknown),
    ;

    enum class Family { DOCUMENT, SHEET, SLIDES, TEXT, IMAGE, MEDIA, ARCHIVE, OTHER }
}

/** Programming languages the highlighter knows, by family of syntax. */
enum class Lang(val label: String) {
    KOTLIN("Kotlin"), JAVA("Java"), C("C"), CPP("C++"), CSHARP("C#"), GO("Go"), RUST("Rust"), SWIFT("Swift"),
    DART("Dart"), SCALA("Scala"), JAVASCRIPT("JavaScript"), TYPESCRIPT("TypeScript"), PYTHON("Python"),
    RUBY("Ruby"), PHP("PHP"), SHELL("Shell"), SQL("SQL"), LUA("Lua"), R("R"), PERL("Perl"), CSS("CSS"),
    GRADLE("Gradle"), INI("INI"), DOCKERFILE("Dockerfile"), MAKEFILE("Makefile"), PLAIN("Text"),
}
