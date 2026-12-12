# رفع الرقيب إلى GitHub

فك ضغط `Al-Raqib-1.2.1-GitHub.zip` بالكامل على الكمبيوتر. داخل `Al-Raqib` مستودع Git محلي على `main` وفيه حفظ أولي واحد. لا تعِد تهيئته. لا توجد حزم APK أو مفاتيح توقيع في المستودع. ابدأ بمستودع **خاص** ما لم تقرر إتاحة المصدر للآخرين.

## الرفع من الطرفية

إذا كان لديك [GitHub CLI](https://cli.github.com/)، افتح الطرفية بجوار مجلد `Al-Raqib`:

```sh
cd Al-Raqib
gh auth login
gh repo create al-raqib --private --source=. --remote=origin --push
```

إذا كان الاسم مستخدمًا على حسابك، اختر غيره. بعد الرفع افتح صفحة المستودع وتأكد من ظهور الملفات على `main`.

**بديل باستخدام Git فقط:** من [GitHub](https://github.com/new) أنشئ مستودعًا خاصًا فارغًا. لا تضف README أو `.gitignore` أو ترخيصًا عند الإنشاء. انسخ رابط HTTPS من صفحة المستودع. استبدل `REMOTE-URL` بالرابط المنسوخ، ثم نفّذ من داخل `Al-Raqib` بعد تسجيل الدخول إلى GitHub بطريقة معتمدة:

```sh
git status
git remote add origin REMOTE-URL
git remote -v
git push -u origin main
```

لا تضع كلمة مرور أو رمز وصول داخل الرابط. إذا وجدت أن `origin` موجود بالفعل، افحص `git remote -v` قبل تغيير أي شيء.

## الرفع من المتصفح فقط

1. أنشئ مستودعًا خاصًا على GitHub. يمكنك اختيار إضافة README عند الإنشاء لتظهر قائمة **Add file**. في المستودع الفارغ توجد أيضًا وصلة **uploading an existing file**.
2. افتح **Add file → Upload files**. ارفع **محتويات** `Al-Raqib` المفكوكة، لا المجلد الأب ولا ملف ZIP. احتفظ بهيكل `app/` و`gradle/`؛ اسحب المجلدات إلى صفحة الرفع من مدير الملفات على كمبيوتر. إن أنشأت README عند إنشاء المستودع، استخدم README المشروع مكانه.
3. لا ترفع مجلد `.git` أو ملفات الجهاز ومفاتيح التوقيع. أظهر الملفات المخفية في مدير الملفات لإضافة `.gitignore` وحده. إذا لم يصل، أنشئه من **Add file → Create new file** وانسخ محتواه من النسخة المفكوكة.
4. راجع أسماء الملفات ثم اضغط **Commit changes**. الرفع من المتصفح ينشئ حفظًا جديدًا ولا ينقل الحفظ الموجود في `.git`. إذا بنيت من نسخة مرفوعة من المتصفح ولم يعمل `./gradlew` على Linux أو macOS، نفّذ `chmod +x gradlew` ثم أعد المحاولة.

قبل إتاحة المستودع للآخرين، راجع تراخيص المصادر والخط والأيقونات في `app/src/main/assets/notices/`. لا يضيف هذا المشروع ترخيصًا لكود التطبيق من تلقاء نفسه. خطوات البناء في `README.md`.

[دليل GitHub لرفع مشروع محلي](https://docs.github.com/en/migrations/importing-source-code/using-the-command-line-to-import-source-code/adding-locally-hosted-code-to-github) · [رفع الملفات من المتصفح](https://docs.github.com/en/repositories/working-with-files/managing-files/adding-a-file-to-a-repository)
