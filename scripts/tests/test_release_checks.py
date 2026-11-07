import sys
from pathlib import Path
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from check_release_manifest import check_pair
from summarize_coverage import summarize, missing_core_execution, CORE_CLASSES


MANIFEST = '''<manifest xmlns:android="http://schemas.android.com/apk/res/android"
package="com.idealplayer.app" android:versionCode="42" android:versionName="1.2.8">
<uses-sdk android:minSdkVersion="26" android:targetSdkVersion="36"/>
<uses-feature android:name="android.software.leanback" android:required="false"/>
<uses-feature android:name="android.hardware.touchscreen" android:required="false"/>
<application android:allowBackup="false" android:banner="@mipmap/ic_banner">
<activity android:name=".MainActivity" android:exported="true" android:supportsPictureInPicture="true">
<intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter>
</activity>
<activity android:name=".TvMainActivity" android:exported="true" android:screenOrientation="landscape">
<intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LEANBACK_LAUNCHER"/></intent-filter>
</activity></application></manifest>'''


class ReleaseManifestTest(unittest.TestCase):
    def test_compiled_and_source_resource_and_enum_spellings_agree(self):
        compiled = MANIFEST.replace('"landscape"', '"0"').replace('@mipmap/ic_banner', '@ref/0x1234')
        self.assertEqual(check_pair(compiled, MANIFEST)["version_code"], "42")

    def test_good_apk_cannot_hide_unsafe_bundle(self):
        unsafe = [
            MANIFEST.replace('<application ', '<application android:debuggable="true" '),
            MANIFEST.replace('<application ', '<application android:testOnly="true" '),
            MANIFEST.replace('</application>', '<receiver android:name="app.BenchmarkFixtureReceiver"/></application>'),
            MANIFEST.replace('<application ', '<uses-permission-sdk-23 android:name="android.permission.REQUEST_INSTALL_PACKAGES"/><application '),
            MANIFEST.replace('android:versionCode="42"', 'android:versionCode="41"'),
            MANIFEST.replace('android:required="false"', 'android:required="true"'),
            MANIFEST.replace('android:allowBackup="false"', 'android:allowBackup="true"'),
        ]
        for bundle in unsafe:
            with self.subTest(bundle=bundle), self.assertRaises(ValueError):
                check_pair(MANIFEST, bundle)

    def test_landscape_or_launcher_on_wrong_activity_cannot_satisfy_tv_contract(self):
        for bundle in [
            MANIFEST.replace('android:screenOrientation="landscape"', '').replace('android:supportsPictureInPicture', 'android:screenOrientation="landscape" android:supportsPictureInPicture'),
            MANIFEST.replace('android.intent.category.LEANBACK_LAUNCHER', 'android.intent.category.DEFAULT'),
        ]:
            with self.subTest(bundle=bundle), self.assertRaises(ValueError):
                check_pair(bundle, bundle)


class CoverageTest(unittest.TestCase):
    def test_nonzero_global_coverage_cannot_hide_missing_core_execution(self):
        report = {"classes": {name: {"line": {"covered": 1}} for name in CORE_CLASSES}}
        self.assertEqual(missing_core_execution(report), [])
        report["classes"][CORE_CLASSES[0]]["line"]["covered"] = 0
        self.assertEqual(missing_core_execution(report), [CORE_CLASSES[0]])

    def test_report_preserves_missed_branches_and_zero_branch_denominator(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "report.xml"
            path.write_text('<report><package name="core"><counter type="BRANCH" missed="0" covered="0"/></package><counter type="LINE" missed="3" covered="1"/><counter type="BRANCH" missed="3" covered="0"/></report>')
            report = summarize(path)
            self.assertEqual(report['total']['line']['percent'], 25)
            self.assertEqual(report['total']['branch']['percent'], 0)
            self.assertIsNone(report['packages']['core']['branch']['percent'])

    def test_empty_or_unexecuted_coverage_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "report.xml"
            for xml in ['<report/>', '<report><counter type="LINE" missed="100" covered="0"/></report>']:
                path.write_text(xml)
                with self.assertRaises(ValueError):
                    summarize(path)
