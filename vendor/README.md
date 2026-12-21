# Vendored ML Kit barcode dependencies (manual build, no Gradle)
Resolved 2026-12-20 from Google Maven POMs for
com.google.mlkit:barcode-scanning:17.3.0 (bundled model).
Kept: barcode-scanning 17.3.0, barcode-scanning-common 17.0.0,
common 18.11.0, vision-common 17.3.0, vision-interfaces 16.3.0,
play-services-mlkit-barcode-scanning 18.3.1, play-services-basement 18.4.0,
play-services-base 18.5.0, play-services-tasks 18.2.0,
transport-api 2.2.1, transport-runtime 2.2.6, transport-backend-cct 2.3.3,
firebase-components 16.1.0, firebase-encoders 16.1.0,
firebase-encoders-json 17.1.0, firebase-annotations 16.0.0,
odml image 1.0.0-beta1, exifinterface 1.0.0, androidx.core 1.2.0,
activity/fragment/loader/viewpager/savedstate/customview 1.0-1.1,
lifecycle 2.0.0, arch core 2.0.0, annotation/collection 1.0.0,
versionedparcelable 1.1.0, javax.inject 1.
Pruned after bytecode reference scan of ML Kit/GMS jars: appcompat,
emoji2, drawerlayout, cursoradapter, vectordrawable, core-ktx,
kotlin-stdlib, startup, tracing (not referenced by the barcode path).
Manifest entries merged by hand into ../AndroidManifest.xml.
Native lib libbarhopper_v3.so + mlkit_barcode_models assets are
packaged from barcode-scanning AAR by build.sh.
Update 2026-12-20: also pruned activity/fragment/loader/viewpager/
savedstate/lifecycle-viewmodel/livedata (kotlin-based savedstate broke R8;
not referenced by barcode path, dontwarn in proguard-rules.pro).
annotation-jvm 1.6.0 + collection 1.1.0 + concurrent-futures +
listenablefuture copied from university-meals vendor tree.
