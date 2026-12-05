import unittest

from shopping_workflow.agent.router import TaskRouter, TaskType, fixed_response


class Classifier:
    def __init__(self, value=None, error=None):
        self.value, self.error = value, error

    def classify(self, query, history):
        if self.error:
            raise self.error
        return self.value


class TaskRouterTest(unittest.TestCase):
    def test_classifier_routes_supported_tasks(self):
        for value, expected in [
            ({'task_type': 'small_talk', 'confidence': 0.99}, TaskType.SMALL_TALK),
            ({'task_type': 'capability', 'confidence': 0.9}, TaskType.CAPABILITY),
            ({'task_type': 'product', 'confidence': 0.8}, TaskType.PRODUCT),
        ]:
            route = TaskRouter(Classifier(value)).route('message')
            self.assertEqual(expected, route.task_type)
            self.assertEqual('llm', route.method)

    def test_invalid_or_failed_classifier_fails_open_to_product(self):
        for classifier in [
            Classifier({'task_type': 'other', 'confidence': 1}),
            Classifier({'task_type': 'product', 'confidence': 2}),
            Classifier(error=TimeoutError()),
        ]:
            route = TaskRouter(classifier).route('message')
            self.assertEqual(TaskType.PRODUCT, route.task_type)
            self.assertEqual('fallback', route.method)

    def test_fixed_responses_are_terminal_and_non_product(self):
        for task in (TaskType.SMALL_TALK, TaskType.CAPABILITY):
            response = fixed_response(TaskRouter(Classifier({'task_type': task.value, 'confidence': 1})).route('x'))
            self.assertEqual('clarification_needed', response['status'])
            self.assertFalse(response['selected_products'])
            self.assertEqual(task.value, response['metadata']['route'])


if __name__ == '__main__':
    unittest.main()

class DeterministicTaskRouterTest(unittest.TestCase):
    def test_greetings_and_capability_do_not_call_classifier(self):
        class ExplodingClassifier:
            def classify(self, *_):
                raise AssertionError('classifier must not run')
        router = TaskRouter(ExplodingClassifier())
        self.assertEqual(TaskType.SMALL_TALK, router.route('Chào bạn').task_type)
        self.assertEqual(TaskType.CAPABILITY, router.route('Bạn là ai và do ai tạo ?').task_type)

    def test_mixed_greeting_remains_product(self):
        class ProductClassifier:
            def classify(self, query, history):
                return {'task_type': 'product', 'confidence': 0.9}
        route = TaskRouter(ProductClassifier()).route('Chào bạn, tư vấn laptop dưới 25 triệu')
        self.assertEqual(TaskType.PRODUCT, route.task_type)
        self.assertEqual('llm', route.method)
