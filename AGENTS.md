# chiaki-ng · แนวทางแก้โค้ดและทดสอบใน fork นี้

[วิธีเริ่มใช้](README.md)

เริ่มด้วย `git status --short --branch` ดู diff เดิมและอ่าน README ก่อนแก้ เก็บงานที่มีอยู่ไว้ ถ้าเป็นบั๊ก ให้ทำซ้ำกับข้อมูลจำลองและจดผลที่คาดหวังก่อนลงมือ

## เริ่มดูตรงไหน

| งานที่เข้ามา | เริ่มที่ไฟล์หรือ repo | สิ่งที่ต้องเช็ก |
| --- | --- | --- |
| เซสชันและการเชื่อมต่อ | [`lib/src/session.c`](lib/src/session.c) และ [`gui/src/streamsession.cpp`](gui/src/streamsession.cpp) | แยกเครือข่ายหลุด ออกจากแอป และตัวถอดรหัสพลาด ตรวจลำดับยกเลิก callback ก่อนคืนหน่วยความจำ |
| จอยและอินพุต | [`gui/src/controllermanager.cpp`](gui/src/controllermanager.cpp) | ลองถอดเสียบกลางสตรีม สลับจอยสองตัว และเสียโฟกัส ตรวจว่าไม่มีปุ่มค้างหรือส่ง input ซ้ำ |
| เพิ่มชุดทดสอบ | [`test/CMakeLists.txt`](test/CMakeLists.txt) | เพิ่มกรณีที่ทำซ้ำได้โดยไม่ต้องใช้บัญชีจริง และตรวจว่าชุดทดสอบถูกรวมใน build |

## ตรวจงานในเครื่อง

อ่าน [`CONTRIBUTOR_GUIDE.md`](CONTRIBUTOR_GUIDE.md) และตั้งค่า CMake พร้อมเปิดชุดทดสอบตามแพลตฟอร์ม ตัวอย่างนี้ใช้ build directory ชื่อ build ที่ configure แล้ว

```sh
git submodule status --recursive
cmake --build build
ctest --test-dir build -R '^unit$' --output-on-failure --no-tests=error
```

ถ้าใช้ตัวสร้างแบบหลาย configuration ให้เลือก configuration เดียวกันตอน build และทดสอบ รายงาน OS, GPU, decoder, รุ่นจอย และขั้นตอนทำซ้ำตามที่เกี่ยวข้อง เทียบเฟรมตกและเวลาแสดงภาพบนอุปกรณ์เดิม

รักษาข้อกำหนดใน [`COPYING`](COPYING) และที่มาของ patch จาก upstream อ่าน [`SECURITY.md`](SECURITY.md) เมื่อพบปัญหาความปลอดภัย ตัดรหัสจับคู่ ที่อยู่เครื่อง และข้อมูลบัญชีออกจากไฟล์แนบก่อนเผยแพร่
