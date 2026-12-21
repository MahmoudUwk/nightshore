# The app's own classes are named in the manifest, in widget metadata and in Glance action callbacks,
# so they keep their names; shrinking is left to work on the libraries.
-keep class io.nightshore.widgets.** { *; }
