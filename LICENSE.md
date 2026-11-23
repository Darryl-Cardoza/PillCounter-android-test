# DispenseSure Proprietary Software License

**Copyright © 2026 RiteTechnologies. All Rights Reserved.**

Product: **DispenseSure**
Document version: 1.0 (Draft — pending legal review)
Effective date: November 20, 2026

> **NOT LEGAL ADVICE.** This is a working draft prepared for internal review. It has not been reviewed by a licensed attorney in any jurisdiction and must be reviewed by qualified intellectual-property / technology counsel — admitted in both the United States and Canada, given DispenseSure's cross-border deployment — before it is relied upon, filed, or shown to any third party.

---

## 0. This Is Not an Open-Source License

This repository, and every file in it, is licensed under the terms below and **under no other license**. In particular, this is **not** the MIT License, the BSD License, the Apache License 2.0, or any other permissive or copyleft open-source license, and none of the rights customarily granted under those licenses (free use, modification, redistribution, sublicensing, or public hosting of forks) are granted here. No license, right, or interest in the Software is granted except as expressly and specifically stated in Section 2.

---

## 1. Definitions

- **"Software"** means the DispenseSure source code, object code, compiled binaries (including `.apk` and `.ipa` build artifacts), models, model weights, training data, datasets, annotations, documentation, designs, configuration files, and all related materials contained in this repository or otherwise produced by RiteTechnologies for DispenseSure, in any form.
- **"Licensor"** means RiteTechnologies, its successors, and assigns.
- **"Authorized User"** means an employee, contractor, or other individual who has been granted express, written, individually-attributable access to this repository by RiteTechnologies for the sole purpose of developing, maintaining, or supporting DispenseSure on RiteTechnologies's behalf.
- **"Automated Agent"** means any bot, crawler, scraper, script, AI model, large language model, autonomous or semi-autonomous software agent, or any other automated or semi-automated system or process, whether or not operated by or on behalf of a person or organization, including but not limited to systems operated by AI developers and providers such as OpenAI, Anthropic, Google, Meta, Microsoft, or any other current or future AI organization.
- **"Protection Measures"** means encryption, obfuscation, license-key gating, anti-tamper code, or any other technological measure RiteTechnologies applies to control access to or use of the Software.

---

## 2. Limited License Grant

Subject to the restrictions in this License, RiteTechnologies grants each Authorized User a **personal, non-exclusive, non-transferable, non-sublicensable, revocable** license to access and use the Software **solely** to perform work expressly assigned by RiteTechnologies. This license:

- terminates automatically and immediately upon the end of the Authorized User's engagement with RiteTechnologies, or upon any breach of this License, whichever occurs first;
- grants no right to use the Software for the benefit of any party other than RiteTechnologies;
- grants no right to retain copies of the Software after the license terminates, except as RiteTechnologies's own records retention policy requires.

No other person or entity, and no Automated Agent acting for any person or entity, is granted any license under this Section.

---

## 3. General Restrictions

Except as expressly permitted in Section 2, no person, entity, or Automated Agent may, without RiteTechnologies's prior written consent:

1. copy, reproduce, distribute, publish, host, mirror, or make the Software available to any third party, in whole or in part;
2. modify, adapt, translate, or create derivative works based on the Software;
3. sell, rent, lease, lend, sublicense, or otherwise transfer any right in the Software;
4. remove, obscure, or alter any copyright, trademark, or proprietary rights notice contained in the Software;
5. use the Software to build, train, evaluate, or improve a competing or similar product or service.

---

## 4. Reverse Engineering — Human and Automated

No person, entity, or Automated Agent may, in whole or in part, and whether directly or by directing, deploying, or permitting a third party or Automated Agent to do so:

(a) decompile, disassemble, decrypt, deobfuscate, or otherwise reverse engineer any compiled form of the Software, including the `.apk` and `.ipa` application packages distributed to end-user devices;

(b) circumvent, bypass, defeat, or attempt to defeat any Protection Measure;

(c) extract, reconstruct, or derive source code, model architecture, model weights, training data, prompts, business logic, or trade secrets from any compiled, obfuscated, encrypted, or otherwise protected form of the Software;

(d) use static analysis, dynamic analysis, binary instrumentation, network traffic interception, memory inspection, or any automated or AI-assisted tooling for any of the purposes in (a)–(c).

**This restriction applies regardless of how the Software was obtained** — including where it was obtained through a public app store, a pharmacy customer's deployment, or any other lawful distribution channel. Lawful possession of a copy of the Software does not include, and may never be read to include, a right to reverse engineer it. Where a jurisdiction's law grants a non-waivable statutory right to reverse engineer limited to achieving interoperability (for example, under the EU Software Directive or analogous law), this Section is not intended to and does not override that specific, narrow statutory right, and RiteTechnologies reserves the right to require a prior written request and to supply the specific interoperability information needed in lieu of reverse engineering, to the extent such law requires.

---

## 5. AI, Automated Agents, and Machine-Learning Use

This Section applies to any person, organization, or Automated Agent that accesses, crawls, scrapes, ingests, processes, analyzes, or otherwise interacts with the Software, whether or not that party has reviewed this License.

5.1 **No training or ingestion.** The Software, including any publicly or semi-publicly reachable portion of it, may not be used, copied, scraped, crawled, or ingested — in whole or in part — to train, fine-tune, evaluate, benchmark, or otherwise improve any artificial intelligence, machine learning, or large language model, or to build any dataset, index, embedding, or derivative representation for such a purpose. This is a reservation of rights for purposes of any applicable text-and-data-mining exception or similar provision (including but not limited to Article 4 of EU Directive 2019/790 and analogous provisions elsewhere); RiteTechnologies expressly opts out of any such exception to the fullest extent it may be reserved by rightsholder notice.

5.2 **No autonomous or agent-directed reverse engineering.** No person or organization may deploy, instruct, configure, or permit an Automated Agent — including a general-purpose AI coding or research agent — to perform any act prohibited by Section 3 or Section 4 of this License on its behalf. Directing an Automated Agent to do what this License prohibits a human from doing is itself a breach of this License by the directing party.

5.3 **Notice to AI developers and operators.** Any organization that develops, operates, deploys, or offers an Automated Agent — including AI model developers and providers — is hereby placed on actual notice of the restrictions in this License. RiteTechnologies reserves all claims available to it under applicable copyright, anti-circumvention (including 17 U.S.C. §1201 and Canada's Copyright Act s.41), trade secret, and unfair competition law against any such organization whose product, service, model, or Automated Agent is used to access, reverse engineer, ingest, or derive the Software, or to direct or assist a third party in doing so, in a manner inconsistent with this License. RiteTechnologies does not represent that this notice alone creates a contractual obligation on a party that has not otherwise agreed to this License; it is given to establish actual knowledge and to support the fullest extent of RiteTechnologies's legal remedies, including with respect to willfulness and damages.

5.4 **No implied consent from access.** The fact that any part of the Software is technically reachable over a network, an app store, or a device does not constitute consent to any use restricted by this Section, by Section 3, or by Section 4.

---

## 6. Technological Protection Measures Notice

RiteTechnologies deploys, or may from time to time deploy, encryption, obfuscation, and other Protection Measures to control access to and use of the Software. **This Section is a factual notice, not merely a license term:** circumventing those measures may independently violate anti-circumvention law (e.g., 17 U.S.C. §1201 in the United States; s.41 of the Copyright Act in Canada) regardless of whether the circumventing party is in a contractual relationship with RiteTechnologies.

---

## 7. Trade Secrets and Confidentiality

The Software, including its training data, annotation methodology, model architecture, data pipelines, and drug-database compilation methods, constitutes RiteTechnologies's confidential information and trade secrets. Access to the Software does not convey any right to use, disclose, or reverse engineer that confidential information, and RiteTechnologies considers any unauthorized acquisition of it — including acquisition by reverse engineering undertaken by improper means or in breach of this License — to be trade-secret misappropriation under the Defend Trade Secrets Act, applicable state Uniform Trade Secrets Act statutes, and Canadian common law, as applicable.

---

## 8. Ownership

RiteTechnologies owns all right, title, and interest in and to the Software, including all intellectual property rights in it. No provision of this License transfers any ownership interest to any Authorized User or any other party.

---

## 9. Third-Party and Open-Source Components

The Software may incorporate third-party or open-source components that are licensed under their own separate terms. Those components, and only those components, are governed by the licenses listed in the accompanying [`license/NOTICE.md`](license/NOTICE.md) file. Nothing in this License extends open-source terms to any part of the Software that RiteTechnologies owns, and nothing in those third-party licenses extends any right to the proprietary portions of the Software.

---

## 10. No Warranty

THE SOFTWARE IS PROVIDED "AS IS," WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE, AND NON-INFRINGEMENT.

## 11. Limitation of Liability

TO THE MAXIMUM EXTENT PERMITTED BY LAW, RITETECHNOLOGIES WILL NOT BE LIABLE FOR ANY INDIRECT, INCIDENTAL, SPECIAL, CONSEQUENTIAL, OR PUNITIVE DAMAGES ARISING OUT OF OR RELATED TO THIS LICENSE OR THE SOFTWARE.

---

## 12. Term and Termination

This License and the limited rights it grants terminate automatically upon any breach. Sections 3 through 11 survive termination indefinitely.

---

## 13. Export Control and Regulatory Note

DispenseSure is deployed in regulated healthcare environments in the United States and Canada. Nothing in this License authorizes use of the Software in a manner inconsistent with HIPAA, applicable DEA controlled-substance recordkeeping requirements, PIPEDA, PHIPA, or other applicable health-data or export-control law.

---

## 14. Governing Law and Venue

This License is governed by the laws of **India**, without regard to conflict-of-laws principles. Any dispute arising under this License will be brought exclusively in the courts located in **Mumbai, Maharashtra, India**, and each party consents to that venue's jurisdiction.

---

## 15. General

If any provision of this License is held unenforceable, the remaining provisions remain in full force. This License is the entire agreement between RiteTechnologies and any Authorized User regarding the Software and supersedes any prior or contemporaneous agreement on that subject, except a separate, duly signed written agreement expressly stating that it supersedes this License.

---

## 16. Contact

Licensing inquiries, permission requests, and notices under this License:

RiteTechnologies — Legal / Licensing
Navshilpvani CHS, Lallubhai Park Rd, Vile Parle (W), Mumbai 400056, Maharashtra, India  
rite@ritetechnologies.net  
+91-9819396642
