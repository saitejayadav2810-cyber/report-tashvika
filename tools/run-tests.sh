#!/bin/bash
# Unit tests for Report Tashvika (manual-build equivalent of ./gradlew test).
set -e -u
export JAVA_HOME=~/workspace/android-sdk/jdk17
export PATH=$JAVA_HOME/bin:$PATH

MB=~/workspace/manual-build
APP=~/workspace/report-tashvika/app
KOTLINC=$MB/tools/kotlinc
TDIR=$MB/test-classes-report-tashvika
rm -rf "$TDIR"; mkdir -p "$TDIR"

CP_TEST="$MB/test-deps/junit-4.13.2.jar:$MB/test-deps/hamcrest-core-1.3.jar"
CP_TEST="$CP_TEST:$KOTLINC/lib/kotlin-stdlib.jar"

echo "=== kotlinc: test + pure sources"
find "$APP/src/test" -name "*.kt" > "$MB/test_kt_report_tashvika.list"
echo "$APP/src/main/java/com/saiteja/reporttashvika/logic/ReportLogic.kt" >> "$MB/test_kt_report_tashvika.list"
echo "$APP/src/main/java/com/saiteja/reporttashvika/logic/AuthLogic.kt" >> "$MB/test_kt_report_tashvika.list"
echo "$APP/src/main/java/com/saiteja/reporttashvika/logic/SheetRowsParser.kt" >> "$MB/test_kt_report_tashvika.list"
echo "$APP/src/main/java/com/saiteja/reporttashvika/data/XlsxReader.kt" >> "$MB/test_kt_report_tashvika.list"
echo "$APP/src/main/java/com/saiteja/reporttashvika/logic/SheetExport.kt" >> "$MB/test_kt_report_tashvika.list"
echo "$APP/src/main/java/com/saiteja/reporttashvika/data/Models.kt" >> "$MB/test_kt_report_tashvika.list"
echo "$APP/src/main/java/com/saiteja/reporttashvika/data/XlsxWriter.kt" >> "$MB/test_kt_report_tashvika.list"
wc -l "$MB/test_kt_report_tashvika.list"
JAVA_OPTS="-Xmx768m" $KOTLINC/bin/kotlinc \
    -jvm-target 17 \
    -cp "$CP_TEST" \
    -d "$TDIR" \
    @"$MB/test_kt_report_tashvika.list" 2>&1 | grep -vE "^warning:" | tail -5
echo "test compile done"

echo "=== JUnit run"
cd "$APP"
"$JAVA_HOME/bin/java" -cp "$TDIR:$CP_TEST" org.junit.runner.JUnitCore \
    com.saiteja.reporttashvika.logic.ReportLogicTest \
    com.saiteja.reporttashvika.logic.FormRulesTest \
    com.saiteja.reporttashvika.logic.SyncMergeTest \
    com.saiteja.reporttashvika.logic.SheetExportTest \
    com.saiteja.reporttashvika.logic.AuthLogicTest \
    com.saiteja.reporttashvika.data.XlsxWriterTest \
    com.saiteja.reporttashvika.data.XlsxReaderTest
