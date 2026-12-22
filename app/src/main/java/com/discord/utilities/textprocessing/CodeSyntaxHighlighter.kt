package com.discord.utilities.textprocessing

import java.util.Locale

/** Offline, single-pass highlighting for tagged fences; ranges use the original UTF-16 offsets. */
internal object CodeSyntaxHighlighter {
    enum class Kind { KEYWORD, TYPE, STRING, NUMBER, COMMENT, FUNCTION, PROPERTY, META, TAG }
    data class Token(val start: Int, val end: Int, val kind: Kind)
    private enum class Comments { C, HASH, DASH, XML, NONE }
    private data class Language(
        val keywords: Set<String>, val types: Set<String>, val comments: Comments = Comments.C,
        val insensitive: Boolean = false, val markup: Boolean = false,
        val properties: Boolean = false, val preprocessor: Boolean = false,
    )
    private fun words(text: String) = text.split(' ').filter(String::isNotEmpty).toSet()
    private fun language(keywords: String, types: String = "", comments: Comments = Comments.C,
                         insensitive: Boolean = false, markup: Boolean = false,
                         properties: Boolean = false, preprocessor: Boolean = false) =
        Language(words(keywords), words(types), comments, insensitive, markup, properties, preprocessor)

    private val aliases = buildMap<String, Language> {
        fun add(tags: String, lang: Language) = tags.split(' ').forEach { put(it, lang) }
        add("c cpp c++ cc cxx h hpp", language(
            "alignas alignof asm auto break case catch class concept const consteval constexpr constinit continue decltype default delete do else enum explicit export extern false for friend goto if inline namespace new noexcept nullptr operator private protected public register requires return sizeof static static_assert struct switch template this throw true try typedef typename union using virtual volatile while",
            "bool char double float int long short signed unsigned void wchar_t size_t string vector map set std uint8_t uint16_t uint32_t uint64_t int8_t int16_t int32_t int64_t",
            preprocessor = true))
        add("java", language(
            "abstract assert break case catch class const continue default do else enum exports extends final finally for if implements import instanceof interface module native new null package private protected public record return sealed static strictfp super switch synchronized this throw throws transient try var volatile while yield true false",
            "boolean byte char double float int long short void String Object Integer Long Double Float Boolean List Map Set ArrayList HashMap System"))
        add("py python py3 ipython gyp", language(
            "and as assert async await break class continue def del elif else except False finally for from global if import in is lambda match case None nonlocal not or pass raise return True try while with yield",
            "bool bytes dict float int list object set str tuple type complex range", Comments.HASH))
        add("js javascript jsx mjs cjs ts typescript tsx mts cts", language(
            "abstract as async await break case catch class const continue debugger declare default delete do else enum export extends false finally for from function get if implements import in instanceof interface let module namespace new null of private protected public readonly return set static super switch this throw true try type typeof undefined var void while with yield",
            "any bigint boolean never number object string symbol unknown Array Boolean Date Error Map Number Object Promise RegExp Set String", properties = true))
        add("kt kts kotlin", language(
            "actual abstract annotation as break by catch class companion const constructor continue crossinline data delegate do dynamic else enum expect external false final finally for fun get if import in infix init inline inner interface internal is lateinit noinline null object open operator out override package private protected public reified return sealed set super suspend tailrec this throw true try typealias val var vararg when where while",
            "Any Boolean Byte Char Double Float Int Long Nothing Short String Unit List Map Set MutableList MutableMap Array"))
        add("rs rust", language(
            "as async await break const continue crate dyn else enum extern false fn for if impl in let loop match mod move mut pub ref return self Self static struct super trait true type unsafe use where while",
            "bool char f32 f64 i8 i16 i32 i64 i128 isize str u8 u16 u32 u64 u128 usize String Vec Option Result Some None Ok Err Box"))
        add("go golang", language(
            "break case chan const continue default defer else fallthrough for func go goto if import interface map package range return select struct switch type var true false nil",
            "any bool byte complex64 complex128 error float32 float64 int int8 int16 int32 int64 rune string uint uint8 uint16 uint32 uint64 uintptr"))
        add("cs csharp", language(
            "abstract as async await base break case catch checked class const continue default delegate do else enum event explicit extern false finally fixed for foreach from get if implicit in interface internal is lock namespace new null operator out override params partial private protected public readonly ref return select sealed set sizeof static struct switch this throw true try typeof unsafe using var virtual volatile where while yield",
            "bool byte char decimal double float int long object sbyte short string uint ulong ushort void String Console Task List Dictionary", preprocessor = true))
        add("sql mysql pgsql postgresql sqlite cql", language(
            "add all alter and any as asc begin between by case check column commit constraint create cross database default delete desc distinct drop else end exists foreign from full group having in index inner insert into is join left like limit not null offset on or order outer over primary references right rollback select set table then union unique update values view when where with true false",
            "bigint bit blob boolean char date decimal double float int integer numeric real smallint text time timestamp varchar", Comments.DASH, insensitive = true))
        add("sh bash shell zsh fish dockerfile docker", language(
            "alias break case continue do done echo elif else esac exit export fi for function if in local read return set source then trap unset until while true false from run cmd entrypoint copy add workdir env expose", comments = Comments.HASH))
        add("json", language("true false null", comments = Comments.NONE, properties = true))
        add("jsonc", language("true false null", properties = true))
        add("yaml yml toml", language("true false null yes no on off", comments = Comments.HASH, properties = true, insensitive = true))
        add("html xml svg xhtml", language("", comments = Comments.XML, markup = true))
        add("css scss less", language("important inherit initial unset none auto relative absolute fixed sticky block inline flex grid", properties = true))
        add("rb ruby", language("alias and begin break case class def do else elsif end ensure false for if in module next nil not or redo rescue retry return self super then true undef unless until when while yield", "Array Hash Integer String Symbol Float Object", Comments.HASH))
        add("swift", language("actor associatedtype async await break case catch class continue default defer do else enum extension fallthrough false fileprivate for func guard if import in init inout internal is let nil open operator private protocol public repeat return rethrows self static struct subscript super switch throw throws true try typealias var where while", "Any Bool Character Double Float Int String UInt Void Array Dictionary Optional"))
        add("php", language("abstract and array as break case catch class clone const continue declare default die do echo else elseif empty enum eval exit extends false final finally fn for foreach function global if implements include include_once instanceof interface isset match namespace new null or print private protected public readonly require require_once return static switch throw trait true try unset use var while xor yield", "bool float int mixed object string void"))
    }

    fun supports(tag: String?): Boolean = tag?.lowercase(Locale.ROOT)?.let(aliases::containsKey) == true

    fun tokenize(tag: String?, code: String): List<Token> {
        val normalized = tag?.lowercase(Locale.ROOT) ?: return emptyList()
        val lang = aliases[normalized] ?: return emptyList()
        val tokens = ArrayList<Token>()
        var i = 0
        var insideTag = false
        var nextTagName = false
        fun add(start: Int, end: Int, kind: Kind) {
            if (end > start) tokens.add(Token(start, end, kind))
            i = end
        }
        fun at(s: String, pos: Int = i) = code.startsWith(s, pos)
        fun afterWhitespace(pos: Int): Int {
            var end = pos
            while (end < code.length && code[end].isWhitespace()) end++
            return end
        }
        fun lineEnd(from: Int) = code.indexOf('\n', from).let { if (it < 0) code.length else it }
        fun closing(delimiter: String, from: Int): Int =
            code.indexOf(delimiter, from).let { if (it < 0) code.length else it + delimiter.length }
        fun quotedEnd(start: Int): Int {
            val quote = code[start]
            val triple = quote.toString().repeat(3)
            val delim = if (at(triple, start)) triple else quote.toString()
            var end = start + delim.length
            while (end < code.length) {
                if (code[end] == '\\') end = (end + 2).coerceAtMost(code.length)
                else if (at(delim, end)) return end + delim.length
                else end++
            }
            return code.length
        }
        fun identifier(c: Char) = c.isLetterOrDigit() || c == '_' || c == '$'
        while (i < code.length) {
            val start = i
            val ch = code[i]
            if (ch.isWhitespace()) { i++; continue }
            when {
                lang.comments == Comments.XML && at("<!--") -> add(start, closing("-->", i + 4), Kind.COMMENT)
                (lang.comments == Comments.C || lang.comments == Comments.DASH) && at("/*") ->
                    add(start, closing("*/", i + 2), Kind.COMMENT)
                lang.comments == Comments.C && at("//") -> add(start, lineEnd(i), Kind.COMMENT)
                lang.comments == Comments.HASH && ch == '#' -> add(start, lineEnd(i), Kind.COMMENT)
                lang.comments == Comments.DASH && at("--") -> add(start, lineEnd(i), Kind.COMMENT)
                lang.preprocessor && ch == '#' -> add(start, lineEnd(i), Kind.META)
                lang.markup && ch == '<' -> {
                    i++
                    if (i < code.length && code[i] == '/') i++
                    insideTag = true
                    nextTagName = true
                    tokens.add(Token(start, i, Kind.TAG))
                }
                lang.markup && ch == '>' && insideTag -> {
                    add(start, i + 1, Kind.TAG)
                    insideTag = false
                }
                lang.markup && !insideTag -> i++
                ch == '"' || ch == '\'' || ch.code == 96 -> {
                    val end = quotedEnd(i)
                    val after = afterWhitespace(end)
                    val property = lang.properties && after < code.length && code[after] == ':'
                    add(start, end, if (property) Kind.PROPERTY else Kind.STRING)
                }
                ch.isDigit() || (ch == '.' && i + 1 < code.length && code[i + 1].isDigit()) -> {
                    i++
                    while (i < code.length) {
                        val c = code[i]
                        if (c.isLetterOrDigit() || c == '_' || c == '.' ||
                            ((c == '+' || c == '-') && code[i - 1] in "eEpP")) i++ else break
                    }
                    tokens.add(Token(start, i, Kind.NUMBER))
                }
                ch == '@' && i + 1 < code.length && code[i + 1].isLetter() -> {
                    i += 2
                    while (i < code.length && identifier(code[i])) i++
                    tokens.add(Token(start, i, Kind.META))
                }
                ch.isLetter() || ch == '_' || ch == '$' -> {
                    i++
                    while (i < code.length && (identifier(code[i]) || (lang.markup && code[i] in "-:."))) i++
                    val word = code.substring(start, i).let { if (lang.insensitive) it.lowercase(Locale.ROOT) else it }
                    val after = afterWhitespace(i)
                    val kind = when {
                        lang.markup && nextTagName -> Kind.TAG.also { nextTagName = false }
                        lang.markup -> Kind.PROPERTY
                        word in lang.types -> Kind.TYPE
                        word in lang.keywords -> Kind.KEYWORD
                        lang.properties && after < code.length && code[after] == ':' -> Kind.PROPERTY
                        after < code.length && code[after] == '(' -> Kind.FUNCTION
                        ch == '$' -> Kind.META
                        else -> null
                    }
                    if (kind != null) tokens.add(Token(start, i, kind))
                }
                else -> i++
            }
        }
        return tokens
    }
}
