# 007: Property (purchase, value, documents)

Status: implemented; not yet used with a real account.

## User needs
- See how much of the house is paid and how much is still to pay.
- See what it may be worth, how much it gained and the profit if sold.
- Record comparable houses, sold or for sale, with price and area.
- Keep the purchase contract, deed, floor plan and other documents.

## Rules
- Value, in this order: your own estimate; area x median price per m2 of sold
  comparables; area x reference price per m2; area x median asking price.
- Profit = value - agency fee - purchase price - purchase costs - works.
  Taxes on the sale and loan costs are not included.
- Comparables and the reference price are typed by the user. There is no
  automatic source of individual sale prices.
- Documents use the same private storage and signed links as invoices.
- Row Level Security on every new table (`supabase/tests/003_property.sql`).

## House details and fixed costs
- Type, typology, year built (the age is computed), condition, energy class and
  certificate year, address, last appraisal.
- A certificate is shown as valid for 10 years, with a warning near the end.
- Postal code search asks geoapi.pt; only the postal code is sent, on request.
- "Show on map" opens OpenStreetMap with the address, only when tapped.
- Fixed costs (monthly, quarterly or yearly) with monthly and yearly totals.

## Not done
- Reading a floor plan to create rooms (it is only stored).
- Importing reference prices from INE.
