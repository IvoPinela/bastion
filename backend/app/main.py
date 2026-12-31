from fastapi import FastAPI

from app.network.router import router as network_router
from app.routes import attachments, expenses, files, health, houses, postal, property, loan, plan, invest, smart, outlook, vision, listings, budget, tenants, agenda


def create_app() -> FastAPI:
    app = FastAPI(title="Bastion API", version="0.1.0")
    app.include_router(health.router)
    app.include_router(houses.router)
    app.include_router(expenses.router)
    app.include_router(attachments.router)
    app.include_router(files.router)
    app.include_router(property.router)
    app.include_router(postal.router)
    app.include_router(plan.router)
    app.include_router(loan.router)
    app.include_router(invest.router)
    app.include_router(smart.router)
    app.include_router(outlook.router)
    app.include_router(tenants.router)
    app.include_router(agenda.router)
    app.include_router(budget.router)
    app.include_router(listings.router)
    app.include_router(vision.router)
    app.include_router(network_router)
    return app


app = create_app()
