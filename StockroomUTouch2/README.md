# Stockroom RFID para sa UTouch 2

Simpleng Android app para sa inventory gamit ang AUTOID UTouch 2 UHF reader.

## Mga function

- Binabasa ang EPC tags sa UTouch 2 habang ini-scan sa screen o gamit ang trigger.
- Binibilang ang bawat naka-link na tag bilang isang piraso at pinagsasama ayon sa SKU.
- Ipinapakita kung ilang piraso ng bawat SKU ang nabasa sa bawat lokasyon.
- Nagse-set up ng sticker sa pamamagitan ng pag-scan nito, paglalagay ng SKU at lokasyon, at pagsusulat ng bagong EPC sa tag.
- Itinatago ang tag mappings sa lokal na storage ng device.

## Pagbuo

1. Buksan ang `StockroomUTouch2` folder sa Android Studio.
2. Gumamit ng JDK 17 at Android SDK 35, pagkatapos hintaying matapos ang Gradle sync.
3. I-build ang `app` bilang debug APK at i-install ito sa UTouch 2.
4. Sa UTouch 2, tiyaking gumagana ang RFID/UHF system service sa vendor RFID app.
5. Sa app, pumunta sa **I-set up ang tag**, i-scan ang isang sticker, ilagay ang SKU at lokasyon, at pindutin ang **Isulat ang EPC at i-save**.
6. Pumunta sa **Inventory** at i-scan ang mga tag para makita ang bilang at lokasyon.

## Tungkol sa SDK

`app/libs/scankey.jar` ay ang ScanKey API stub mula sa ibinigay na UTouch 2 sample. Ginagamit ito para irehistro ang trigger events 248, 249, at 250; ang aktuwal na ScanKey service ay dapat manggaling sa UTouch 2 firmware.

Ginagamit ng app ang UTouch 2 system UHF service na `com.seuic.uhf` para sa inventory at EPC write. Hindi kailangan ang UHF JAR para makapag-compile dahil runtime reflection ang gamit ng bridge, pero kailangang naroon at enabled ang system service sa device. Ang EPC write ay para sa EPC memory bank, address 4, at 12-byte EPC.

## Paalala

Wala sa project ang APK na naka-test sa physical UTouch 2. Kailangang i-build at subukan sa mismong device bago gamitin sa aktuwal na stock. Ang quantity ay bilang ng natatanging tags na nabasa; kung may isang RFID sticker para sa bawat piraso, lalabas ang tamang bilang ng piraso.
