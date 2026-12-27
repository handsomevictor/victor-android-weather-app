# The saved pages of the app contain the names of these classes. R8 would choose other names in every version. Android 13 and 17 do not give
# the saved pages to the next version, but nothing promises that.
-keepnames class * implements androidx.navigation3.runtime.NavKey
