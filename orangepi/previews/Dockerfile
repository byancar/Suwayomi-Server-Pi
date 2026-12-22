FROM python:3.13-slim
RUN pip install --no-cache-dir --only-binary=:all: Pillow==12.2.0 waitress==3.0.2
COPY worker.py /app/worker.py
USER 1000:1000
CMD ["python", "-B", "/app/worker.py"]
