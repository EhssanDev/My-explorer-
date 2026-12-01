package dev.ehssan.myexplorer

import android.content.Context
import android.view.View

/** Tiny ar/en localization helper, same shape as the other apps. Arabic is the source
 *  language used as the map's keys and as the fallback when a key is missing. */
object L {
    private var lang = "ar"

    fun load(ctx: Context) {
        lang = ctx.getSharedPreferences("me_cfg", Context.MODE_PRIVATE).getString("lang", "ar") ?: "ar"
    }

    fun set(ctx: Context, l: String) {
        lang = l
        ctx.getSharedPreferences("me_cfg", Context.MODE_PRIVATE).edit().putString("lang", l).apply()
    }

    fun next(): String = if (lang == "ar") "en" else "ar"
    fun name(): String = if (lang == "ar") "العربية" else "English"
    fun dir(): Int = if (lang == "ar") View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    fun isAr(): Boolean = lang == "ar"

    fun t(ar: String): String {
        if (lang == "ar") return ar
        return map[ar] ?: ar
    }

    private val map: Map<String, String> = mapOf(
        "الرئيسية" to "Home",
        "تصفح" to "Browse",
        "الإعدادات" to "Settings",
        "البحث" to "Search",
        "فرز" to "Sort",
        "الاسم" to "Name",
        "التاريخ" to "Date",
        "الحجم" to "Size",
        "النوع" to "Type",
        "مجلد جديد" to "New folder",
        "اسم المجلد" to "Folder name",
        "إنشاء" to "Create",
        "إلغاء" to "Cancel",
        "حفظ" to "Save",
        "حذف" to "Delete",
        "نسخ" to "Copy",
        "قص" to "Cut",
        "لصق" to "Paste",
        "إعادة تسمية" to "Rename",
        "مشاركة" to "Share",
        "فك الضغط" to "Extract",
        "فتح باستخدام" to "Open with",
        "تثبيت" to "Install",
        "تم التحديد" to "selected",
        "تحديد الكل" to "Select all",
        "إلغاء التحديد" to "Deselect",
        "مجلد فارغ" to "Empty folder",
        "لا توجد ملفات هنا" to "No files here",
        "حذف العناصر المحددة؟" to "Delete the selected items?",
        "تم الحذف" to "Deleted",
        "تم النسخ" to "Copied",
        "تم النقل" to "Moved",
        "تم اللصق" to "Pasted",
        "تم الإنشاء" to "Created",
        "موجود مسبقاً" to "Already exists",
        "عنصر" to "item",
        "عناصر" to "items",
        "مجلد" to "folder",
        "مجلدات" to "folders",
        "ملف" to "file",
        "ملفات" to "files",
        "التخزين الداخلي" to "Internal storage",
        "الصور" to "Images",
        "الفيديو" to "Videos",
        "الصوتيات" to "Audio",
        "المستندات" to "Documents",
        "التنزيلات" to "Downloads",
        "الأرشيفات" to "Archives",
        "التطبيقات" to "Apps",
        "كل الملفات" to "All files",
        "الأحدث" to "Recent",
        "لا يوجد ملفات حديثة" to "No recent files",
        "مستخدم" to "used",
        "متاح" to "free",
        "الإذن" to "Permission",
        "إذن الوصول لكل الملفات" to "All files access",
        "مطلوب للتصفح والفك التلقائي للضغط" to "Needed to browse storage and auto-extract zips",
        "ممنوح" to "Granted",
        "غير ممنوح — اضغط للسماح" to "Not granted — tap to allow",
        "المراقبة التلقائية" to "Automatic watching",
        "فك ضغط ملفات ZIP الجديدة تلقائياً" to "Automatically extract new ZIP files",
        "مجلدات المراقبة" to "Watched folders",
        "إضافة مجلد" to "Add folder",
        "اللغة" to "Language",
        "عن التطبيق" to "About",
        "يراقب مجلدات جهازك ويفك ضغط أي ملف ZIP جديد تلقائياً، بالإضافة لإدارة ملفات كاملة." to
            "Watches your device's folders and automatically extracts any new ZIP file, plus full file management.",
        "جاري فك الضغط" to "Extracting",
        "تم فك ضغط" to "Extracted",
        "فشل فك الضغط" to "Extraction failed",
        "اضغط لفتح المجلد" to "Tap to open the folder",
        "مراقبة الملفات المضغوطة نشطة" to "Watching for new ZIP files",
        "تعديل يوم" to "Edit day",
        "حجم غير معروف" to "Unknown size",
        "تحديد موقع" to "Choose location",
        "اختر" to "Choose",
        "لا يمكن حذف هذا المجلد" to "This folder can't be deleted",
        "الاسم مستخدم بالفعل" to "That name is already used",
        "أدخل اسماً" to "Enter a name",
        "تفاصيل" to "Details",
        "المسار" to "Path",
        "آخر تعديل" to "Last modified",
        "تم عرض" to "Showing",
        "من" to "of"
    )
}
