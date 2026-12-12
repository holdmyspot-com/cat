import time

from src.service import Service


def test_service_ready():
    service = Service()
    time.sleep(30)
    assert service.ready()
