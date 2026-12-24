# Release checks

Test environment: connected Samsung phone running Android 13.

- Built release, ran Android lint (0 errors, 28 warnings) and verified APK signatures v2 and v3. Version 1.1 adds network access for web results and autocomplete.
- Installed with no permissions. Checked empty People tab. Restored the existing contacts and three media grants. Denied calendar and confirmed search remained usable.
- Checked case-insensitive Clock search and launch, Wi-Fi alias and confirmation cancellation, empty results, clear input, category selection, rapid scrolling, and the Actions widget entry intent with keyboard focus.
- Opened and cancelled Android's folder picker. Paused, toggled a source, resumed, cleared and rebuilt. Observed six records return. Confirmed scheduled job registration and invoked job 42.
- With photo recognition enabled, searched for Bluetooth on a temporary image containing that word. Found it via OCR. Removed the image, disabled recognition and verified the index count returned to six.

Not covered: selecting a persistent document tree, populated calendar search, home launcher widget placement, external service submission, large libraries, other Android versions, or an independent security audit.

## 1.1 checks
Verified the signed update installed on the connected Android 13 device. Typed solar in Web, selected the live solar system suggestion and confirmed results displayed in the app. Back returned to the search field. Tested the Files prompt and verified the shared file index after Android granted access. Offline suggestion fallback is implemented but network loss was not simulated.

## 1.2 device checks
Signed release installed on Samsung Android 13. Lint reported 0 errors and 30 warnings. Tested temporary synthetic XLSX, CSV, DOCX XML, plain text and scanned PDF records. Confirmed five matches for Madhav, no values from unrelated records or Madhavi, and the single expected XLSX match plus source preview for Madhav Kumar. Removed test files. Repeated the example search with two eligible files and no clear match.

## 1.3 device checks
Verified the installed version on Samsung Android 13 after signing. Release lint completed with 0 errors and 30 warnings. Using synthetic CSV and plain-text files, verified an arbitrary locker color field, a project deadline in a multi-record document, a matching exhibition passage, a roll number with leading zeros and a nonexistent passport field that returned no match. Removed test files. These examples do not represent the device owner's information.

## 1.4 device checks
Signed release on the same Samsung Android 13 phone. Build and lint completed with 0 errors and 33 warnings. Five temporary synthetic records were used. Searching for where Madhav trains followed the Falcons membership in roster.txt to practice details in venues.txt and returned Riverside Stadium in Jaipur. A competing Panthers venue was ignored. Asking how long staff can get money back for cab rides extracted thirty days from an employee taxi reimbursement policy. Asking for Madhav's salary returned no matching passage. Removed the test records, restarted and verified version 1.4. These are test data, not personal facts. Large-library accuracy and multilingual questions were not benchmarked.

## 1.5 Spotlight and indexed retrieval

On a Galaxy S23 with Android API 37, tested the signed APK using the existing phone files. A temporary CSV used for an initial check was removed before the comparison. The 1.4 build was still reading documents 35 seconds after entering the query. After the first index pass the same roll-number question returned the matching scanned PDF page 11 in 1.5. Following a cold restart of the updated app, the result was visible by the screen capture completed 1.063 seconds after input. These samples include capture and keyboard overhead and do not measure initial indexing. No existing phone documents were edited to test change detection. Verified dark/light home layout, widget navigation and return from the keyboard. Lint completed with 0 errors and 42 warnings.

## 1.6 on Samsung Galaxy S23, API 37
Built and installed the signed release. Lint completed with 0 errors and 54 warnings. The previously indexed page 11 roll-number answer appeared by the capture completed 1.157 seconds after typing. On the installed home screen widget, the translucent search panel returned the same number and source with no MainActivity transition. A cold restart displayed 5,132 catalog items with a completed index. This does not time a full rebuild.

Created and removed a Mind Space project link, a manual ticket and a temporary reminder during testing. Android's alarm service recorded the reminder. No waiting for scheduled notification delivery. Imported an existing scanned PDF into the ticket editor and confirmed an editable text draft. Cancelled before saving. No new test documents were put on the phone. Did not quantify OCR accuracy across file types or verify all saved attachment formats.
