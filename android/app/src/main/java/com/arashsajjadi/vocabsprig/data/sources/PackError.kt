package com.arashsajjadi.vocabsprig.data.sources

/** One code per reason a package is refused. The codes are stable and listed in docs/LEXPACK.md. */
enum class PackError(val code: String, val summary: String) {
    NOT_A_PACKAGE("not_a_package", "This is not a VocabSprig package."),
    CORRUPT_ARCHIVE("corrupt_archive", "The package file is damaged or incomplete."),
    UNSUPPORTED_ARCHIVE("unsupported_archive", "The package uses a ZIP feature that is not allowed."),
    ARCHIVE_TOO_LARGE("archive_too_large", "The package file is larger than allowed."),
    EXPANDED_TOO_LARGE("expanded_too_large", "The unpacked package would be larger than allowed."),
    TOO_MANY_MEMBERS("too_many_members", "The package has too many files."),
    RECORD_TOO_LARGE("record_too_large", "One record is larger than allowed."),
    ABSOLUTE_PATH("absolute_path", "A file name is an absolute path."),
    PATH_TRAVERSAL("path_traversal", "A file name points outside the package."),
    SYMLINK("symlink", "The package contains a link or special file."),
    DUPLICATE_MEMBER("duplicate_member", "A file name appears twice."),
    CONFUSABLE_MEMBER("confusable_member", "File names look alike or use characters that can be mistaken."),
    NESTED_ARCHIVE("nested_archive", "The package contains another archive."),
    SCRIPT("script", "The package contains a script or program."),
    UNEXPECTED_MEMBER("unexpected_member", "The package contains a file that does not belong in it."),
    MISSING_MEMBER("missing_member", "A required file is missing."),
    INVALID_UTF8("invalid_utf8", "Text in the package is not valid UTF-8."),
    INVALID_JSON("invalid_json", "A data file is not valid JSON."),
    DUPLICATE_KEY("duplicate_key", "A record repeats a field name."),
    INVALID_FIELD("invalid_field", "A record does not follow the package format."),
    UNSAFE_TEXT("unsafe_text", "A text field contains markup or hidden control characters."),
    UNSUPPORTED_VERSION("unsupported_version", "The package needs a different app or format version."),
    UNKNOWN_FEATURE("unknown_feature", "The package needs a feature this app does not have."),
    DIGEST_MISMATCH("digest_mismatch", "A file does not match its checksum."),
    SIZE_MISMATCH("size_mismatch", "A file does not match its listed size."),
    COUNT_MISMATCH("count_mismatch", "The record counts do not match the manifest."),
    DUPLICATE_ID("duplicate_id", "Two records use the same identifier."),
    BROKEN_REFERENCE("broken_reference", "A record refers to something that is not there."),
    RIGHTS_REFUSED("rights_refused", "The package includes material that may not be redistributed."),
    INVALID_EXERCISE("invalid_exercise", "A question lacks a single clear answer or gives it away."),
    HELD_OUT_LEAK("held_out_leak", "A sentence kept for later checks is also used for practice."),
    CATALOGUE_CONFLICT("catalogue_conflict", "A word reuses the ID of a different catalogue word."),
    REVISION_CONFLICT("revision_conflict", "This revision is already installed with different content."),
    NO_SPACE("no_space", "There is not enough free storage."),
}

data class PackProblem(
    val error: PackError,
    val detail: String,
    val member: String? = null,
    val line: Int? = null,
) {
    /** For the learner: what is wrong and where. */
    val text: String
        get() {
            val where = listOfNotNull(member, line?.let { "line $it" }).joinToString(", ")
            return "${error.summary} " + if (where.isEmpty()) "($detail)" else "($where: $detail)"
        }
}

/** A package is installed whole or not at all, so problems are reported together and nothing is written. */
class PackRejected(val problems: List<PackProblem>) : Exception(problems.joinToString("; ") { "${it.error.code}: ${it.detail}" }) {
    constructor(error: PackError, detail: String, member: String? = null, line: Int? = null) :
        this(listOf(PackProblem(error, detail, member, line)))

    val error: PackError get() = problems.first().error
}
