-keep class net.zetetic.database.sqlcipher.** { *; }
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn java.beans.ConstructorProperties
-dontwarn java.beans.Transient
-keep class com.privatevault.app.watch.WatchAccount { *; }
-keep class com.privatevault.app.watch.WatchSnapshot { *; }
-keep class com.privatevault.app.watch.WatchMark { *; }
-keep class com.privatevault.app.data.Sync*Entity { *; }
-keepattributes Signature
# Commons CSV marks CSVPrinter with SpotBugs' @SuppressFBWarnings, a build-time annotation that is not
# shipped. The CSV export (#36) keeps CSVPrinter, so R8 now sees the reference.
-dontwarn edu.umd.cs.findbugs.annotations.**
