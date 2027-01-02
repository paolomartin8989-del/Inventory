# Stockroom RFID para sa UTouch 2

Simpleng Android app para sa inventory gamit ang AUTOID UTouch 2 UHF reader.

## Mga function

- Binabasa ang EPC tags sa UTouch 2 habang ini-scan sa screen o gamit ang trigger.
- Ipinapakita ang bilang ng bawat SKU sa loob ng bawat group. Isang natatanging RFID sticker ang katumbas ng isang piraso.
- Sa **Hanapin**, piliin kung SKU o EPC Tag number ang target. Habang ini-scan, may tunog na bumibilis at lumalakas kapag lumalakas ang RSSI; ipinapakita ng arrow ang heading na nakakuha ng pinakamalakas na signal.
- Sa tag setup, pumili ng dating group sa dropdown o gumawa ng bago, ilagay ang SKU, at i-scan ang isa o maraming sticker.
- Ipinapakita ng setup ang EPC number ng bawat na-scan na sticker. Pindutin ang **CLEAR** para alisin ang listahan o **I-scan ulit** para magsimula muli.
- Isang EPC tag lang ang puwedeng i-link sa isang SKU. Ang matagumpay na write ay gumagawa ng natatanging EPC para sa bawat sticker.
- Pinagsasama ang SKU na magkapareho kahit magkaiba ang malaking/maliit na letra.
- Itinatago ang tag mappings sa lokal na storage ng device.

## Pagbuo

1. Buksan ang `StockroomUTouch2` folder sa Android Studio.
2. Gumamit ng JDK 17 at Android SDK 35, pagkatapos hintaying matapos ang Gradle sync.
3. I-build ang `app` bilang debug APK at i-install ito sa UTouch 2.
4. Sa UTouch 2, tiyaking gumagana ang RFID/UHF system service sa vendor RFID app.
5. Sa app, pumunta sa **Setup**, piliin o gumawa ng group, ilagay ang SKU, at i-scan ang mga sticker. Suriin ang mga EPC number bago pindutin ang **Isulat at i-link ang mga tag**.
6. Pumunta sa **Stock** at i-scan ang mga item. Lalabas ang bilang ng bawat SKU, nakaayos sa group.
7. Gamitin ang **Hanapin**, piliin ang SKU o EPC, at ilagay ang target. Iikot nang dahan-dahan ang reader para maihambing ang signal.

## Pag-download ng APK mula sa GitHub

Kapag nasa repository na ang workflow na `.github/workflows/build-utouch2.yml`, automatic itong magbu-build kapag may pagbabago sa `StockroomUTouch2` sa branch na `feat/utouch2-stockroom`. Puwede rin itong patakbuhin mano-mano sa **Actions** tab sa GitHub: piliin ang **Build UTouch 2 stockroom APK**, pindutin ang **Run workflow**, at piliin ang branch.

Pagkatapos ng matagumpay na build, buksan ang run at i-download ang artifact na `utouch2-stockroom-debug-apk`. Nasa loob nito ang `app-debug.apk`.

## Tungkol sa SDK

`app/libs/scankey.jar` ay ang ScanKey API stub mula sa ibinigay na UTouch 2 sample. Ginagamit ito para irehistro ang trigger events 248, 249, at 250; ang aktuwal na ScanKey service ay dapat manggaling sa UTouch 2 firmware.

Ginagamit ng app ang UTouch 2 system UHF service na `com.seuic.uhf` para sa inventory at EPC write. Hindi kailangan ang UHF JAR para makapag-compile dahil runtime reflection ang gamit ng bridge, pero kailangang naroon at enabled ang system service sa device. Ang EPC write ay para sa EPC memory bank, address 4, at 12-byte EPC.

## Paalala

Ang scan result ay bilang ng natatanging sticker na nadetect sa kasalukuyang scan. Kung may isang RFID sticker sa bawat piraso, makikita ang dami ng nadetect na piraso ayon sa group at SKU. Sa **Hanapin**, ginagamit ng tunog at arrow ang RSSI at compass heading kapag inilalabas ng UTouch 2 ang mga ito. Approximation ang arrow mula sa direksyong nakakuha ng pinakamalakas na signal; hindi ito UWB-style na eksaktong direksyon o distansya. Kung hindi inilalabas ng reader ang RSSI o walang compass sensor ang device, ipapakita ng app ang limitasyong iyon.

Wala sa project ang APK na naka-test sa physical UTouch 2. Kailangang subukan sa mismong device bago gamitin sa aktuwal na stock.
