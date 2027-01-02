# Keep stack samples, view and adapter names meaningful in this minified channel only.
-keepnames class com.example.c001apk.**
-keepclassmembernames class com.example.c001apk.** { <methods>; }
-keepnames class * extends android.view.View
-keepnames class * extends androidx.recyclerview.widget.RecyclerView$LayoutManager
-keepnames class * extends androidx.recyclerview.widget.RecyclerView$Adapter
-keepnames class * extends androidx.recyclerview.widget.RecyclerView$ViewHolder
