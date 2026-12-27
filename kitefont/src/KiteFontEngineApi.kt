package io.github.yuroyami.kitefont

/**
 * Marks the parts of the font engine that a document engine needs, such as a PDF reader that opens damaged
 * fonts and picks glyphs by name or by code. An app does not need them: [KiteFont] and [KiteShaper] are enough.
 *
 * These parts can change or go in any minor release. Code that uses them opts in with
 * `@OptIn(KiteFontEngineApi::class)`.
 */
@RequiresOptIn(
    message = "This is a part of the font engine, which can change in any minor release. Most code needs only KiteFont and KiteShaper.",
    level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.PROPERTY, AnnotationTarget.FUNCTION, AnnotationTarget.CONSTRUCTOR)
public annotation class KiteFontEngineApi
