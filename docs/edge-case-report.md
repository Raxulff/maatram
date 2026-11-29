| Event | Check | Expected | Got | Result |
|---|---|---|---|---|
| 1 zero applicants | allocation still succeeds | (200, 0, 0) | (200, 0, 0) | pass |
| 1 zero applicants | SPOC picking with nobody selected | (200, 0) | (200, 0) | pass |
| 2 one seat | one selected, nobody waitlisted | {'SELECTED': 1, 'NOT_SELECTED': 2} | {'NOT_SELECTED': 2, 'SELECTED': 1} | pass |
| 3 waitlist withdraws | before | {'SELECTED': 1, 'WAITLISTED': 2} | {'SELECTED': 1, 'WAITLISTED': 2} | pass |
| 3 waitlist withdraws | selected unchanged, waitlist shrinks | (1, 1) | (1, 1) | pass |
| 4 buffer runs out | first decline: waitlist promoted | (2, 0) | (2, 0) | pass |
| 4 buffer runs out | second decline: one seat stays empty | 1 | 1 | pass |
| 4 buffer runs out | re-run never re-selects people who declined | 1 | 1 | pass |
| 5 bad dates | end before start refused | 400 | 400 | pass |
| 5 bad dates | deadline after start refused | 400 | 400 | pass |
| 5 bad dates | cannot publish after the deadline | 400 | 400 | pass |
| 5 bad dates | cannot allocate a draft | 409 | 409 | pass |
| 6 zones | zone 1 student cannot join a zone 4 event | 403 | 403 | pass |
| 6 zones | zone 4 student can join | 200 | 200 | pass |
| 6 zones | unverified student sees no events | 403 | 403 | pass |
| 7 change of mind | answering twice keeps one application | 2 | 2 | pass |
| 7 change of mind | the latest eagerness counts | HIGH | HIGH | pass |
| 7 change of mind | seats still exact after all that | (1, 1) | (1, 1) | pass |
| 8 manual | unverified student cannot be added | 409 | 409 | pass |
| 8 manual | a reason is required | 400 | 400 | pass |
| 8 manual | manual add on a full event is an override (allowed) | (200, 2) | (200, 2) | pass |
| 8 manual | after a re-run the manual entry keeps the seat and capacity holds | 1 | 1 | pass |
| 9 attendance | cannot open before allocation | 409 | 409 | pass |
| 9 attendance | no QR before attendance opens | 409 | 409 | pass |
| 9 attendance | a QR for another event is refused | 409 | 409 | pass |
| 9 attendance | a tampered QR is refused | 400 | 400 | pass |
| 9 attendance | a real QR checks in | 200 | 200 | pass |
| 9 attendance | a student who did not apply gets no QR | 403 | 403 | pass |
| 9 attendance | complete: one present, one absent | (200, 1, 1) | (200, 1, 1) | pass |
| 9 attendance | cannot complete twice | 409 | 409 | pass |
| 9 attendance | no instructions after completion | 409 | 409 | pass |
| 9 attendance | completed event cannot be deleted | 409 | 409 | pass |
| 10 extras | announce before allocation reaches nobody | (200, 0) | (200, 0) | pass |
| 10 extras | SPOCs only after allocation | 409 | 409 | pass |
| 10 extras | one SPOC for the one college | (200, 1) | (200, 1) | pass |
| 10 extras | picking again adds nobody | 0 | 0 | pass |
| 10 extras | making another SPOC replaces the first (1 per college) | 1 | 1 | pass |
| 10 extras | the SPOC sees the badge for this event | True | True | pass |
| 10 extras | too-long message refused | 400 | 400 | pass |
| 10 extras | unsafe video link refused | 400 | 400 | pass |
