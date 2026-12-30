# 009 · Value and renting (Portugal only)

## Goal
For the selected house, show what it may be worth over time and what renting it would bring,
compared with selling it. Everything is an estimate and the screen says so.

## Requirements
- R1 Value from the purchase (price, date) to today, then 1 to 40 years ahead with low, base and
  high yearly rates, all editable. Today's value is the one on the Property screen when there is
  one, otherwise the price moved by the INE index.
- R2 Renting: rent, empty months, rent increase, condominium, IMI, house insurance, maintenance,
  management fee, IRS rate, and the home loan when there is one. Cash flow a month and a year,
  profit after tax, gross and net yield, years to recover the investment.
- R3 Renting against selling today, after the same number of years.
- R4 Charts: value with scenario band, donut of expenses, bars of cash flow, lines of added up
  cash flow and of renting against selling. Each has its figures in text.
- R5 One record per house (`house_invest`): members read, owners and editors write.

## Calculations
- Yearly rent = monthly rent × (12 − empty months), with the yearly increase from year 2.
- IRS = rate × (rent − condominium, IMI, insurance, maintenance, management), never below zero.
- Cash flow = rent − running costs − IRS − loan instalments and loan insurance.
- Yields are on today's value. Years to recover = total invested ÷ (rent − costs − IRS).
- Sale: agency fee from the Property screen; IRS = user's rate × half of
  (price − fee − purchase price − purchase costs − works).
- Sell now: what is left after fee, IRS and loan, growing at the "return elsewhere" rate.
  Rent then sell: added up cash flow + net sale after N years − loan still owed.

## Sources (checked 30 December 2026)
| Figure | Source |
|---|---|
| Annual average change 2016-2025: 7.1, 9.2, 10.3, 9.6, 8.8, 9.4, 12.6, 8.2, 9.1, 17.6 (mean 10.2) | INE, IPHab releases; 4th quarter 2025 release, March 2026: https://www.ine.pt/ngt_server/attachfileu.jsp?look_parentBoui=782896328&att_display=n&att_download=y |
| +15.2% year on year, 3rd quarter 2026 | INE, IPHab, 23 December 2026, as reported: https://eco.sapo.pt/2026/12/23/venda-de-casas-cai-21-e-precos-aumentam-152-num-ano/ |
| 2% low scenario | European Central Bank inflation target |
| 28% other rents, 25% home rents; −10, −15, −20 points for permanent home leases of 5, 10, 20 years; −2 per renewal (up to −10) | IRS Code art. 72: https://info.portaldasfinancas.gov.pt/pt/informacao_fiscal/codigos_tributarios/cirs_rep/Pages/irs72.aspx |
| Deductible expenses | IRS Code art. 41: https://info.portaldasfinancas.gov.pt/pt/informacao_fiscal/codigos_tributarios/cirs_rep/Pages/irs41.aspx |
| 10% on rents up to 2.5 × 2026 minimum wage (€2,300), income from 1 January 2026 to 31 December 2029 | Decree-Law 97/2026 of 20 May, EBF art. 45-C: https://files.diariodarepublica.pt/1s/2026/05/09700/0001400040.pdf |
| 2027 State Budget art. 106(1) ends the 10%; signed 23 December 2026, sent to the Constitutional Court; Government says it will not apply it | https://eco.sapo.pt/2026/12/23/seguro-promulga-orcamento-para-2027-mas-leva-normas-ao-constitucional/ |

## Not confirmed
- Publication of the 2027 State Budget in Diário da República, and its final wording.
- Whether leases signed before 2027 keep the 10% rate (an interpretation, not in the law text).
- That management fees and multi-risk insurance are accepted as deductions (art. 41 names rent
  insurance; the general rule is expenses actually paid to obtain the rent).
- The 2020, 2022 and 2024 INE yearly figures come from the differences stated in the following
  year's release.

## Not modelled
Adding rent to other income, withholding, losses carried forward, the extra 5 points for a lower
rent, the loss of the long-lease reductions for rents far above the local limit, the inflation
coefficient and reinvestment exemption on a sale, AIMI, and later changes to the loan rate.
