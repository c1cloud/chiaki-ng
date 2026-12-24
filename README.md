<!-- c1-guide -->

# chiaki-ng · ตัวเล่น Remote Play แบบโอเพนซอร์ส

[คู่มือแก้โค้ดและทดสอบ](AGENTS.md)

ที่นี่เป็น fork ของ chiaki-ng สำหรับงานตัวเล่น Remote Play ถ้าเปิดตัวเล่นได้แต่ภาพหรือจอยทำงานผิด ให้จดระบบปฏิบัติการ รุ่นโปรแกรม และขั้นตอนที่ทำให้อาการเกิดซ้ำ แล้วเริ่มดูจากส่วนที่รับผิดชอบด้านล่าง

## เปิดไฟล์ไหนก่อนดี

| ถ้าจะดูเรื่องนี้ | เริ่มที่นี่ |
| --- | --- |
| หน้าต่างโปรแกรมและการรับอินพุต | [`gui`](gui) |
| ไลบรารีที่ใช้ร่วมกัน | [`lib`](lib) |
| โค้ดฝั่ง Android | [`android`](android) |
| คู่มือสำหรับผู้ร่วมพัฒนา | [`CONTRIBUTOR_GUIDE.md`](CONTRIBUTOR_GUIDE.md) |
| ใบอนุญาต | [`COPYING`](COPYING) |

## ลองใช้ในเครื่อง

หลัง clone ด้วย Git ให้ดึง submodule ตามรุ่นที่โครงการกำหนด

```sh
git submodule update --init --recursive
git submodule status --recursive
```

เลือกขั้นตอนบิลด์ให้ตรงกับระบบที่ใช้จากคู่มือต้นทางด้านล่าง ก่อนเผยแพร่ให้ตรวจใบอนุญาตของโครงการและส่วนประกอบที่นำมาใช้ด้วย

## ไปต่อที่ไหนดี

| โปรเจกต์ | หน้าที่ |
| --- | --- |
| [chiaki-ng](https://github.com/c1cloud/chiaki-ng/tree/docs/c1-guide) **← คุณอยู่ที่นี่** | ซอร์สของ fork นี้ |
| [chiaki-ng ต้นทาง](https://github.com/chiaki-ng/chiaki-ng) | โครงการต้นทางและประวัติรุ่น |
| [คู่มือการใช้งาน](https://chiaki-ng.github.io/chiaki-ng/) | เริ่มใช้งานและดูแพลตฟอร์มที่รองรับ |

---

## เอกสารเดิมและรายละเอียดเพิ่มเติม

<!-- end-c1-guide -->


![chiaki-ng Logo](gui/res/chiaking-logo.svg)

# [chiaki-ng](https://chiaki-ng.github.io/chiaki-ng/)

An open source PlayStation remote play project serving as the next-generation of Chiaki with improvements and ongoing support now that the original Chiaki project is in maintenance mode only. [Click here to see the accompanying site for documentation, updates and more](https://chiaki-ng.github.io/chiaki-ng/).

## Discord
[chiaki-ng community Discord](https://discord.gg/tAMbRuwXDH)

## Official downloads
Only download chiaki-ng from these sources:

- [GitHub Releases](https://github.com/chiaki-ng/chiaki-ng/releases)
- [Flathub](https://flathub.org/apps/io.github.streetpea.Chiaki4deck)
- winget: `winget install --id=StreetPea.chiaki-ng -e`
- Homebrew: `brew install --cask streetpea/streetpea/chiaki-ng`

Other websites offering chiaki-ng downloads, such as chiaki-ng.com, are not run by this project, and we can't vouch for the files they serve.

## Disclaimer
This project is not endorsed or certified by Sony Interactive Entertainment LLC.

Chiaki is a Free and Open Source Software Client for PlayStation 4 and PlayStation 5 Remote Play
for Linux, FreeBSD, OpenBSD, Android, macOS, Windows, Nintendo Switch and potentially even more platforms.
